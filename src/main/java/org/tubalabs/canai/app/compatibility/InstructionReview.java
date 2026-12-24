package org.tubalabs.canai.app.compatibility;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.compatibility.RepositoryDiscovery.Mode;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.restart.RestartPendingException;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.BoardSkills;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.git.GitDocuments;
import org.tubalabs.canai.integration.git.GitDocuments.Blob;
import org.tubalabs.canai.integration.git.GitDocuments.Snapshot;
import org.tubalabs.canai.integration.git.GitDocuments.Tree;
import org.tubalabs.canai.integration.git.GitSkills.Target;

@Service
@RequiredArgsConstructor
public class InstructionReview {
  private final BoardSkills skills;
  private final BoardSettingsManager settings;
  private final BoardMemoryManager memories;
  private final GitDocuments git;
  private final RepositoryDiscovery discovery;
  private final ReviewStore store;
  private final Map<String, Result> results = new ConcurrentHashMap<>();
  private final Set<String> migrating = ConcurrentHashMap.newKeySet();

  @EventListener(OwnershipAcquired.class)
  void clear() {
    results.clear();
  }

  public record Inputs(BoardBaseDbo board, String branch, EngineChoice engine,
                       Map<UUID, MemoryDbo> entries) {
  }

  @Builder(toBuilder = true)
  public record Result(UUID id, Inputs inputs, Snapshot source, Assessment assessment,
                       Map<String, Blob> watched, boolean reused) {
  }

  public Result latest(BoardBaseDbo board) {
    final Result result = results.get(board.id());
    return result != null && result.inputs().board().equals(board) ? result : null;
  }

  public void invalidate(BoardBaseDbo board) {
    results.remove(board.id());
    store.invalidate(board);
  }

  public Result inspect(BoardBaseDbo board, boolean fresh) throws IOException {
    final Result previous = latest(board);
    final Result result = run(board, previous, fresh ? Mode.MANUAL : Mode.SCHEDULED);
    memories.requireEnabled(board);
    if (!result.reused()) {
      store.save(result);
    }
    if (!result.reused() || previous == null) {
      store.resume(board);
    }
    results.put(board.id(), result);
    return result;
  }

  public Result migrate(BoardBaseDbo board, UUID assessmentId) throws IOException {
    final Result current = latest(board);
    if (current == null || !current.id().equals(assessmentId) || !current.assessment().warning()) {
      throw stale();
    }
    if (!migrating.add(board.id())) {
      throw new ReviewFailure("Migration analysis is already running for this board.");
    }
    try {
      final Result migration = run(board, current, Mode.MIGRATION);
      memories.requireEnabled(board);
      final Result latest = latest(board);
      if (latest == null || !latest.id().equals(assessmentId)) {
        throw stale();
      }
      return migration;
    } finally {
      migrating.remove(board.id());
    }
  }

  private Result run(BoardBaseDbo board, Result previous, Mode mode)
      throws IOException {
    memories.requireEnabled(board);
    final Target target = skills.testing(board);
    final Tree tree = git.tree(target);
    final MemoryService products = memories.forBoard(board);
    if (mode != Mode.SCHEDULED || previous == null) {
      products.refreshProducts();
    }
    final KnowledgeVersion knowledge = products.current();
    final Inputs inputs = new Inputs(board, target.branch(),
        settings.loadTicketDefaults(board).suggestedDesignEngine().orElseThrow(() ->
            new ReviewFailure("Choose a design engine in Board settings and run again.")),
        knowledge.snapshot().products());
    final boolean reusable = previous != null && inputs.equals(previous.inputs())
        && previous.watched().equals(ReviewScope.watched(tree, previous.assessment()));
    if (mode == Mode.MIGRATION
        && (!reusable || !previous.source().revision().equals(tree.revision()))) {
      throw stale();
    }
    if (mode != Mode.MIGRATION && previous != null && !reusable) {
      // Keep a prior completion on disk, but don't present known stale evidence as current.
      results.remove(board.id(), previous);
    }
    if (mode == Mode.SCHEDULED) {
      if (reusable) {
        return reuse(previous, tree);
      }
      if (previous == null) {
        final Optional<Result> saved = store.restore(inputs, target, tree);
        if (saved.isPresent()) {
          return saved.get();
        }
      }
      checkInterruption(inputs);
    }
    try {
      final ReviewEvidence evidence = discovery.inspect(inputs, target, tree, knowledge.revision(),
          mode);
      return new Result(UUID.randomUUID(), inputs, evidence.source(), evidence.assessment(),
          ReviewScope.watched(tree, evidence.assessment()), false);
    } catch (final RestartPendingException restart) {
      if (mode == Mode.SCHEDULED) {
        store.interrupted(inputs);
      }
      throw restart;
    }
  }

  private static Result reuse(Result previous, Tree tree) {
    final Snapshot old = previous.source();
    return old.revision().equals(tree.revision()) ? previous.toBuilder().reused(true).build()
        : previous.toBuilder().id(UUID.randomUUID()).reused(true)
            .source(new Snapshot(tree.revision(), old.files(), old.modes())).build();
  }

  private void checkInterruption(Inputs inputs) throws IOException {
    final Optional<Instant> interrupted = store.interruption(inputs);
    if (interrupted.isPresent() && interrupted.get()
        .plusSeconds(settings.cacheLifetimes(inputs.board()).backgroundStatus())
        .isAfter(Instant.now())) {
      throw new ReviewDeferred(interrupted.get());
    }
  }

  private static ReviewFailure stale() {
    return new ReviewFailure("Review inputs changed. Run compatibility again before migration.");
  }
}
