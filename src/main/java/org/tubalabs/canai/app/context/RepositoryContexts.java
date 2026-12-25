package org.tubalabs.canai.app.context;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.codebase.CodebaseMemory;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ContextSettingsDbo;
import org.tubalabs.canai.app.settings.ContextSettingsDbo.Detail;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Operation;
import org.tubalabs.canai.integration.ai.RepositoryBaseline;
import org.tubalabs.canai.integration.ai.RepositoryFork;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.git.RepositoryTree;
import org.tubalabs.canai.integration.git.TestingSnapshot;

@Component
@RequiredArgsConstructor
@Slf4j
public class RepositoryContexts {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final CodebaseMemory memory;
  private final TestingSnapshot snapshots;
  private final RepositoryTree trees;
  private final HarnessRegistry harnesses;
  private final BoardPromptManager prompts;
  private final Map<Slot, Coverage> coverage = new ConcurrentHashMap<>();
  private final Map<Slot, Ready> ready = new ConcurrentHashMap<>();

  @EventListener(OwnershipAcquired.class)
  void clear() {
    ready.clear();
    coverage.clear();
  }

  private static ContextSettingsDbo warmup(ContextSettingsDbo settings) {
    // A change to the independent warning threshold must not invalidate a prepared map.
    return settings.toBuilder().warningBytes(ContextSettingsDbo.DEFAULT_WARNING).build();
  }

  public void refresh(BoardBaseDbo board) {
    try {
      final ContextSettingsDbo context = warmup(settings.context(board));
      final boolean chat = enabled(board, context, PromptType.INVESTIGATION);
      final boolean work = enabled(board, context, PromptType.IMPLEMENTATION)
          || enabled(board, context, PromptType.IMPLEMENTATION_RESUME);
      if (!chat) {
        forget(new Slot(board.id(), Operation.PROMPT));
      }
      if (!work) {
        forget(new Slot(board.id(), Operation.IMPLEMENTATION));
      }
      if (!chat && !work) {
        return;
      }
      final BoardSettingsDbo defaults = settings.loadTicketDefaults(board);
      final String branch = defaults.testingBranch().orElseThrow();
      final Path source = boards.sourceCheckoutDirectory(board);
      final String revision = snapshots.tracked(source, branch);
      final boolean indexed = context.detail() == Detail.MAXIMUM
          && memory.status(board).revision().filter(revision::equals).isPresent();
      final Snapshot snapshot = new Snapshot(board, context, source, branch, revision, indexed);
      defaults.suggestedInvestigationEngine().filter(ignored -> chat).ifPresent(engine ->
          warm(snapshot, Operation.PROMPT, engine));
      defaults.suggestedImplementationEngine().filter(ignored -> work).ifPresent(engine ->
          warm(snapshot, Operation.IMPLEMENTATION, engine));
    } catch (final IOException | RuntimeException failure) {
      log.debug("Repository context unavailable for {}", board.id(), failure);
    }
  }

  private boolean enabled(BoardBaseDbo board, ContextSettingsDbo settings, PromptType type) {
    try {
      return settings.detail() != Detail.OFF && prompts.forBoard(board).wantsRepository(type);
    } catch (final IOException | RuntimeException unavailable) {
      return false;
    }
  }

  private void forget(Slot slot) {
    ready.remove(slot);
    coverage.remove(slot);
  }

  public List<String> coverage(BoardBaseDbo board, ContextSettingsDbo settings) {
    return coverage.entrySet().stream().filter(entry -> entry.getKey().board.equals(board.id())
        && entry.getValue().settings.equals(warmup(settings))).map(entry ->
            (entry.getKey().operation == Operation.PROMPT ? "Investigation" : "Implementation")
                + " · " + entry.getValue().summary).sorted().toList();
  }

  private void warm(Snapshot snapshot, Operation operation, EngineChoice engine) {
    final Slot slot = new Slot(snapshot.board().id(), operation);
    final Ready previous = ready.get(slot);
    final Optional<Harness> available = harnesses.find(engine.harness()).filter(Harness::enabled);
    if (available.isEmpty()) {
      return;
    }
    final Harness harness = available.get();
    final int window = harness.contextWindow(engine);
    if (previous != null && previous.snapshot.equals(snapshot) && previous.engine.equals(engine)
        && previous.window == window && previous.expires.isAfter(Instant.now())) {
      return;
    }
    forget(slot);
    // One byte per token conservatively bounds token use for byte-pair tokenizers.
    final int limit = Math.min(snapshot.context.tokens(), window / 2);
    if (limit < 400) {
      coverage.put(slot, new Coverage(snapshot.context,
          "Skipped. Allowance " + limit + " bytes is too small for a map and update."));
      return;
    }
    final List<String> files = trees.files(snapshot.source, snapshot.revision);
    final JsonNode graph = graph(snapshot);
    final RepositoryMap result = RepositoryMap.render(snapshot.revision, files, graph,
        limit - limit / 5, snapshot.context.detail());
    final String map = result.text();
    coverage.put(slot, new Coverage(snapshot.context, result.summary(snapshot.context.detail(),
        snapshot.indexed, window, limit)));
    if (!map.isEmpty() && !Thread.currentThread().isInterrupted()) {
      harness.warm(engine, map).ifPresent(receipt -> ready.put(slot,
          new Ready(snapshot, engine, receipt, RepositoryMap.size(map), window,
              Instant.now().plusSeconds(snapshot.indexed && graph.isMissingNode() ? 30 : 3600))));
    }
  }

  private JsonNode graph(Snapshot snapshot) {
    if (snapshot.indexed) {
      try {
        return memory.calls(snapshot.board, snapshot.revision);
      } catch (final IOException | RuntimeException unavailable) {
        log.debug("Using filenames for {}", snapshot.board.id());
      }
    }
    return MissingNode.getInstance();
  }

  public Optional<RepositoryFork> fork(BoardBaseDbo board, HarnessRequest request,
      Optional<String> target, PromptType type) {
    final Ready candidate = ready.get(new Slot(board.id(), request.operation()));
    if (candidate == null || request.thread().isPresent()
        || type.operation() != request.operation() || request.access() != type.access()
        || !(type.integratesTesting() || type == PromptType.INVESTIGATION)
        || !enabled(board, candidate.snapshot.context, type)
        || !candidate.engine.equals(request.choice())
        || !candidate.expires.isAfter(Instant.now())) {
      return Optional.empty();
    }
    try {
      final Snapshot snapshot = candidate.snapshot;
      if (!snapshot.board.equals(board) || !snapshot.context.equals(warmup(settings.context(board)))
          || !snapshot.source.equals(boards.sourceCheckoutDirectory(board))
          || settings.loadBranches(board).testingBranch().filter(snapshot.branch::equals).isEmpty()
          || snapshot.indexed && memory.status(board).revision()
              .filter(snapshot.revision::equals).isEmpty()) {
        return Optional.empty();
      }
      final String checkout = trees.head(request.workspace());
      if (target.isPresent() && !checkout.equals(target.get())) {
        return Optional.empty();
      }
      final String update = RepositoryMap.update(snapshot.revision, checkout,
          trees.changes(snapshot.source, request.workspace(), snapshot.revision, checkout),
          snapshot.context.detail());
      final long bytes = (long) candidate.bytes + RepositoryMap.size(update);
      // Reserve at least a quarter window for harness instructions, tools and actual work.
      if (bytes <= Math.min(snapshot.context.tokens(), candidate.window / 2)
          && bytes + RepositoryMap.size(request.prompt()) <= candidate.window * 3L / 4) {
        return Optional.of(new RepositoryFork(candidate.receipt, update));
      }
    } catch (final IOException | RuntimeException failure) {
      log.debug("Skipping repository context for {}", board.id(), failure);
    }
    return Optional.empty();
  }

  private record Coverage(ContextSettingsDbo settings, String summary) {
  }

  private record Slot(String board, Operation operation) {
  }

  private record Snapshot(BoardBaseDbo board, ContextSettingsDbo context, Path source,
                          String branch, String revision, boolean indexed) {
  }

  private record Ready(Snapshot snapshot, EngineChoice engine, RepositoryBaseline receipt,
                       int bytes, int window, Instant expires) {
  }
}
