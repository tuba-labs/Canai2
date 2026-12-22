package org.tubalabs.canai.app.compatibility;

import java.io.IOException;
import java.util.Map;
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
    return results.get(board.id());
  }

  public void invalidate(BoardBaseDbo board) {
    results.remove(board.id());
  }

  public Result inspect(BoardBaseDbo board, boolean fresh) throws IOException {
    final Result previous = latest(board);
    try {
      final Result result = run(board, previous, fresh ? Mode.MANUAL : Mode.SCHEDULED);
      memories.requireEnabled(board);
      results.put(board.id(), result);
      return result;
    } catch (final RestartPendingException restart) {
      throw restart;
    } catch (final IOException | RuntimeException failure) {
      invalidate(board);
      throw failure;
    }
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
    if (mode != Mode.SCHEDULED) {
      products.refreshProducts();
    }
    final KnowledgeVersion knowledge = products.current();
    final Inputs inputs = new Inputs(board, target.branch(),
        settings.loadTicketDefaults(board).suggestedDesignEngine().orElseThrow(() ->
            new ReviewFailure("Choose a design engine in Board settings and run again.")),
        knowledge.snapshot().products());
    final boolean same = previous != null && inputs.equals(previous.inputs());
    if (mode == Mode.MIGRATION
        && (!same || !previous.source().revision().equals(tree.revision()))) {
      throw stale();
    }
    if (mode == Mode.SCHEDULED && same && previous.watched().equals(
        ReviewScope.watched(tree, previous.assessment()))) {
      final Snapshot old = previous.source();
      return old.revision().equals(tree.revision()) ? previous.toBuilder().reused(true).build()
          : previous.toBuilder().id(UUID.randomUUID()).reused(true)
              .source(new Snapshot(tree.revision(), old.files(), old.modes())).build();
    }
    final ReviewEvidence evidence = discovery.inspect(inputs, target, tree, knowledge.revision(),
        mode);
    return new Result(UUID.randomUUID(), inputs, evidence.source(), evidence.assessment(),
        ReviewScope.watched(tree, evidence.assessment()), false);
  }

  private static ReviewFailure stale() {
    return new ReviewFailure("Review inputs changed. Run compatibility again before migration.");
  }
}
