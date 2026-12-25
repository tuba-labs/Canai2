package org.tubalabs.canai.app.ai;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.agent.RunDetached;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.CreationSession;
import org.tubalabs.canai.app.investigation.ProposalSession;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.submission.PromptWarnings;
import org.tubalabs.canai.app.usage.Attempt;
import org.tubalabs.canai.app.usage.UsageCollector;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.ai.RunCounters;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer.Span;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

@Component
public class HarnessRunManager {
  private final Optional<BoardMcpAccess> connections;
  private final BoardSettingsManager settings;
  private final HarnessActivity activity;
  private final Optional<UsageCollector> collector;
  private final Optional<PromptWarnings> warnings;
  private final ReentrantLock lock = new ReentrantLock(true);
  private final Condition available = lock.newCondition();
  private final Set<CompletableFuture<?>> stopping = ConcurrentHashMap.newKeySet();
  private int readers;

  public HarnessRunManager(BoardSettingsManager settings) {
    this(settings, Optional.empty());
  }

  public HarnessRunManager(BoardSettingsManager settings, Optional<BoardMcpAccess> connections) {
    this(settings, connections, new HarnessActivity());
  }

  HarnessRunManager(BoardSettingsManager settings, Optional<BoardMcpAccess> connections,
      HarnessActivity activity) {
    this(settings, connections, activity, Optional.empty());
  }

  HarnessRunManager(BoardSettingsManager settings, Optional<BoardMcpAccess> connections,
      HarnessActivity activity, Optional<UsageCollector> collector) {
    this(settings, connections, activity, collector, Optional.empty());
  }

  @Autowired
  HarnessRunManager(BoardSettingsManager settings, Optional<BoardMcpAccess> connections,
      HarnessActivity activity, Optional<UsageCollector> collector,
      Optional<PromptWarnings> warnings) {
    this.warnings = warnings;
    this.collector = collector;
    this.settings = settings;
    this.connections = connections;
    this.activity = activity;
  }

  public HarnessRun start(Harness harness, HarnessRequest request, BoardBaseDbo board,
      Optional<String> revision) {
    return admitted(request, () -> launch(harness, request,
        access -> access.connect(board, revision)));
  }

  public HarnessResult converse(BoardBaseDbo board, Harness harness, HarnessRequest request,
      Runnable discard) {
    return converse(board, harness, request, discard, run -> {});
  }

  public HarnessResult converse(BoardBaseDbo board, Harness harness, HarnessRequest request,
      Runnable discard, Consumer<HarnessRun> started) {
    return converse(board, harness, request, discard, started, Optional.empty());
  }

  public HarnessResult converse(BoardBaseDbo board, Harness harness, HarnessRequest request,
      Runnable discard, Consumer<HarnessRun> started, Optional<String> revision) {
    return converse(board, harness, request, discard, started, revision,
        Attempt.interactive(board.id(), UUID.randomUUID(), request.choice(), "INVESTIGATION",
            List.of()));
  }

  public HarnessResult converse(BoardBaseDbo board, Harness harness, HarnessRequest request,
      Runnable discard, Consumer<HarnessRun> started, Optional<String> revision, Attempt attempt) {
    final HarnessRun run = startConversation(board, harness, request, revision, attempt);
    return awaitConversation(harness, run, discard, started);
  }

  /** The caller must await completion and register any cancellation with cancel. */
  public HarnessRun startConversation(BoardBaseDbo board, Harness harness, HarnessRequest request,
      Optional<String> revision, Attempt attempt) {
    if (request.access() != Access.READ_ONLY || Thread.currentThread().isInterrupted()) {
      throw new AgentException("Cannot start a read-only conversation.");
    }
    return submitted(board, attempt, request,
        () -> start(harness, request, board, revision));
  }

  public HarnessResult propose(BoardBaseDbo board, Harness harness, HarnessRequest request,
      Runnable discard, Consumer<HarnessRun> started, Optional<String> revision, Attempt attempt,
      ProposalSession session) {
    if (request.access() != Access.READ_ONLY || !harness.supportsBoardMcp()
        || Thread.currentThread().isInterrupted()) {
      throw new AgentException("Investigation proposals require read-only board MCP access.");
    }
    final Attempt usage = session.downloadsOnly()
        ? privateAttempt(board, request).toBuilder().start(attempt.start()).build() : attempt;
    final HarnessRun run = submitted(board, usage, request,
        () -> admitted(request, () -> launch(harness, request,
            access -> access.propose(board, session.downloadsOnly() ? Optional.empty() : revision,
                session))));
    return awaitConversation(harness, run, discard, started);
  }

  public HarnessResult createTickets(BoardBaseDbo board, Harness harness, HarnessRequest request,
      CreationSession session, Attempt attempt) {
    if (request.access() != Access.READ_ONLY || !harness.supportsBoardMcp()
        || Thread.currentThread().isInterrupted()) {
      throw new AgentException("Automatic creation requires a read-only run with board MCP.");
    }
    final HarnessRun run = submitted(board, attempt, request,
        () -> admitted(request, () -> launch(harness, request,
            access -> access.connectCreation(board, session))));
    return awaitConversation(harness, run, session::close, ignored -> {});
  }

  public HarnessResult awaitConversation(Harness harness, HarnessRun run, Runnable discard,
      Consumer<HarnessRun> started) {
    try {
      started.accept(run);
      return HarnessRun.await(run, harness.runTimeout());
    } catch (final RuntimeException e) {
      if (e.getCause() instanceof java.util.concurrent.ExecutionException failure
          && failure.getCause() instanceof RunDetached detached) {
        throw detached;
      }
      discard.run();
      run.cancel();
      run.completion().handle((value, failure) -> null).toCompletableFuture().join();
      throw e;
    }
  }

  public HarnessRun start(Harness harness, HarnessRequest request, BoardBaseDbo board,
      TicketPromptRequestDbo exchange, Duration timeout) {
    return start(harness, request, board, exchange, timeout, Optional.empty());
  }

  public HarnessRun start(Harness harness, HarnessRequest request, BoardBaseDbo board,
      TicketPromptRequestDbo exchange, Duration timeout, Optional<Supplier<HarnessRun>> service) {
    return start(harness, request, board, exchange, timeout, service,
        Attempt.ticket(board.id(), exchange));
  }

  public HarnessRun start(Harness harness, HarnessRequest request, BoardBaseDbo board,
      TicketPromptRequestDbo exchange, Duration timeout, Optional<Supplier<HarnessRun>> service,
      Attempt attempt) {
    return submitted(board, attempt, request,
        () -> ticket(harness, request, board, exchange, timeout, service));
  }

  public HarnessRun attach(BoardBaseDbo board, TicketPromptRequestDbo exchange,
      Supplier<HarnessRun> start) {
    return tracked(board, Attempt.ticket(board.id(), exchange), new RunCounters(),
        () -> observe(start));
  }

  public HarnessRun isolated(Harness harness, HarnessRequest request, BoardBaseDbo board,
      PromptType type) {
    return isolated(harness, request, board, type.name());
  }

  public HarnessRun isolated(Harness harness, HarnessRequest request, BoardBaseDbo board,
      String purpose) {
    final Attempt attempt = Attempt.interactive(board.id(), UUID.randomUUID(), request.choice(),
        purpose, List.of());
    return submitted(board, attempt, request, () -> start(harness, request));
  }

  private static Attempt privateAttempt(BoardBaseDbo board, HarnessRequest request) {
    return Attempt.interactive(board.id(), UUID.randomUUID(), request.choice(),
        "Private work", List.of());
  }

  public HarnessRun privateInvestigation(BoardBaseDbo board, HarnessRequest request,
      Supplier<HarnessRun> authorized) {
    return submitted(board, privateAttempt(board, request), request, () -> {
      final HarnessRun run = request.access() == Access.READ_ONLY
          ? admitted(request, authorized) : authorized.get();
      activity.observe(run, request.counters());
      return run;
    });
  }

  private HarnessRun submitted(BoardBaseDbo board, Attempt attempt, HarnessRequest request,
      Supplier<HarnessRun> launch) {
    final HarnessRun run = tracked(board, attempt, request.counters(), launch);
    warnings.ifPresent(observer -> observer.submitted(board, attempt, request, run));
    return run;
  }

  private HarnessRun tracked(BoardBaseDbo board, Attempt attempt, RunCounters counters,
      Supplier<HarnessRun> launch) {
    return collector.map(usage -> usage.observe(board, attempt, counters, launch))
        .orElseGet(launch);
  }

  private HarnessRun ticket(Harness harness, HarnessRequest request, BoardBaseDbo board,
      TicketPromptRequestDbo exchange, Duration timeout, Optional<Supplier<HarnessRun>> service) {
    if (exchange.type().fragment()) {
      throw new AgentException("Cannot run a shared prompt fragment.");
    }
    if (request.access() == Access.YOLO && exchange.type() != PromptType.YOLO_EXECUTE) {
      throw new AgentException("Unrestricted access requires a YOLO execution exchange.");
    }
    if (exchange.type().yolo()) {
      synchronized (settings) {
        try {
          final Access expected = exchange.type() == PromptType.YOLO_EXECUTE
              ? Access.YOLO : Access.READ_ONLY;
          if (request.access() != expected || !settings.yolo(board).enabled()) {
            throw new AgentException("YOLO access is unavailable.");
          }
          return service.map(this::observe).orElseGet(() -> startRun(harness, request));
        } catch (final IOException failure) {
          throw new AgentException("Could not check local YOLO settings.", failure);
        }
      }
    }
    if (exchange.correctionOf().isPresent()
        || exchange.type() == PromptType.TICKET_CLASSIFICATION) {
      if (request.operation() != HarnessRequest.Operation.TEXT_ONLY || !harness.supportsTextOnly()) {
        throw new AgentException("This request requires a text-only harness.");
      }
      // Already admitted as a ticket worker. Never provision board access for classification.
      return startRun(harness, request);
    }
    if (service.isPresent()) {
      return observe(service.orElseThrow());
    }
    if (exchange.type().allowsResourceLeases(request.access())) {
      return launch(harness, request, access ->
          access.connectWorkspace(board, exchange, request.workspace(), timeout));
    }
    if (exchange.type() == PromptType.DESIGN || exchange.type() == PromptType.REPAIR
        || exchange.type() == PromptType.CODE_HEALTH
        || exchange.type() == PromptType.DREAMING || exchange.type().maintenance()) {
      // The ticket worker already holds a write slot. Both operations have read-only access.
      return launch(harness, request, access -> access.connect(board, exchange.contextRevision()));
    }
    return start(harness, request, board, exchange.contextRevision());
  }

  private HarnessRun launch(Harness harness, HarnessRequest request,
      Function<BoardMcpAccess, Optional<McpConnection>> connect) {
    if (request.operation() == HarnessRequest.Operation.COMPACT) {
      if (!harness.supportsCompaction()) {
        throw new AgentException("The selected engine cannot compact context.");
      }
      return startRun(harness, request);
    }
    if (!harness.supportsBoardMcp() || request.access() == Access.REPOSITORY_CLEANUP) {
      return startRun(harness, request);
    }
    final McpConnection connection = connections.flatMap(connect)
        .orElseThrow(() -> new AgentException(
            "Canai MCP is unavailable. Check the local listener and retry the run."));
    try {
      final HarnessRun run = startRun(harness, request.withMcp(connection));
      run.completion().whenComplete((result, failure) -> connection.close());
      return run;
    } catch (final RuntimeException | Error e) {
      connection.close();
      throw e;
    }
  }

  public HarnessRun start(Harness harness, HarnessRequest request) {
    return admitted(request, () -> startRun(harness, request));
  }

  private HarnessRun startRun(Harness harness, HarnessRequest request) {
    final HarnessRun run = invoke(harness, request);
    activity.observe(run, request.counters());
    return run;
  }

  private static HarnessRun invoke(Harness harness, HarnessRequest request) {
    return request.timer().map(timer -> timer.launch(harness, request))
        .orElseGet(() -> harness.start(request));
  }

  public HarnessRun observe(Supplier<HarnessRun> start) {
    final HarnessRun run = start.get();
    activity.observe(run);
    return run;
  }

  private HarnessRun admitted(HarnessRequest request, Supplier<HarnessRun> launch) {
    if (request.access() == Access.YOLO) {
      throw new AgentException("YOLO requires an authorized ticket worker.");
    }
    if (request.access() != Access.READ_ONLY) {
      return launch.get();
    }
    try (final Span ignored = request.timer().map(timer -> timer.measure(Phase.CAPACITY))
        .orElse(() -> {})) {
      acquire();
    }
    try {
      final HarnessRun run = launch.get();
      // Cancellation can return before the process stops. Count it until completion.
      run.completion().whenComplete((result, failure) -> release());
      return run;
    } catch (final RuntimeException | Error e) {
      release();
      throw e;
    }
  }

  public void cancel(HarnessRun run) {
    // A timed-out caller can finish before Codex has shut down its process tree.
    final CompletableFuture<?> stopped = run.completion().toCompletableFuture();
    stopping.add(stopped);
    stopped.whenComplete((result, failure) -> stopping.remove(stopped));
    run.cancel();
  }

  public void awaitCancellations() {
    CompletableFuture.allOf(stopping.toArray(CompletableFuture<?>[]::new))
        .handle((result, failure) -> null).join();
  }

  private void acquire() {
    try {
      lock.lockInterruptibly();
      try {
        while (readers >= settings.loadScheduling().readOnlyParallelism().orElseThrow()) {
          // Recheck increases even when all current runs are still active.
          available.await(1, TimeUnit.SECONDS);
        }
        readers++;
      } finally {
        lock.unlock();
      }
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AgentException("Interrupted waiting for a read-only run.", e);
    } catch (final IOException | IllegalArgumentException e) {
      throw new AgentException("Cannot read scheduling settings.", e);
    }
  }

  private void release() {
    lock.lock();
    try {
      readers--;
      available.signal();
    } finally {
      lock.unlock();
    }
  }
}
