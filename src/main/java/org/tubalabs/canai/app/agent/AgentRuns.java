package org.tubalabs.canai.app.agent;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.agent.RunSnapshot.State;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.HarnessSteering.Delivery;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer;

@RequiredArgsConstructor
@Slf4j
final class AgentRuns {
  private final HarnessRegistry harnesses;
  private final RunStore store;
  private final Function<RunSubmission, McpConnection> connect;
  private final Map<UUID, ManagedRun> active = new HashMap<>();
  private final Map<UUID, Integer> repositoryBytes = new HashMap<>();
  private boolean draining;

  synchronized int repositoryBytes(UUID id) {
    return repositoryBytes.getOrDefault(id, -1);
  }

  synchronized RunSnapshot submit(RunSubmission submission) throws IOException {
    final UUID id = submission.id();
    final boolean known = store.reserved(id);
    if (!known && draining) {
      throw new IllegalStateException("Agent service draining.");
    }
    final RunReceiptDbo receipt = store.reserve(submission);
    if (known) {
      return inspect(id);
    }
    final PreparationTimer timer = new PreparationTimer();
    final ManagedRun run;
    try {
      run = launch(submission, receipt, timer);
    } catch (final RuntimeException failed) {
      final RunSnapshot result = new RunSnapshot(id, receipt.deadline(), State.START_FAILED,
          OptionalInt.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
          OptionalInt.empty(), Instant.now(), timer.startup(Optional.empty()));
      store.complete(result);
      return result;
    }
    active.put(id, run);
    Thread.startVirtualThread(() -> save(run.finish()));
    return run.live();
  }

  private ManagedRun launch(RunSubmission submission, RunReceiptDbo receipt,
      PreparationTimer timer) {
    final SteeringChannel steering = new SteeringChannel(message -> {});
    final HarnessRequest original = submission.invocation();
    final HarnessRequest request = submission.request().type().supportsSteering()
        && submission.request().type().access() == original.access()
        && submission.request().type().operation() == original.operation()
        ? original.toBuilder().responseText(Optional.of(steering)).build() : original;
    final Harness harness = harnesses.find(request.choice().harness())
        .filter(Harness::enabled).orElseThrow();
    final boolean mcp = submission.request().type().connectsBoard(harness, request.access(),
        request.operation());
    final Optional<McpConnection> connection = mcp
        ? Optional.of(connect.apply(submission)) : Optional.empty();
    try {
      final HarnessRun run = timer.launch(harness,
          connection.map(request::withMcp).orElse(request));
      try {
        final Optional<ProcessHandle> child = run.process();
        if (child.isPresent()) {
          store.track(receipt, child.get());
        }
      } catch (final IOException | RuntimeException failure) {
        log.error("Process identity unavailable for agent run {}", receipt.id());
      }
      try {
        run.onUsage(total -> request.counters().sample(System.currentTimeMillis(), total));
      } catch (final RuntimeException unsupported) {
        log.debug("Managed incremental telemetry unavailable.");
      }
      if (request.repositoryFork().isPresent()) {
        repositoryBytes.put(receipt.id(), request.counters().repositoryBytes());
      }
      return new ManagedRun(receipt, run, connection, timer, request.counters(), steering);
    } catch (final RuntimeException failure) {
      connection.ifPresent(McpConnection::close);
      throw failure;
    }
  }

  private synchronized void save(RunSnapshot result) {
    while (true) {
      try {
        store.complete(result);
        active.remove(result.id());
        notifyAll();
        return;
      } catch (final IOException failure) {
        log.error("Could not retain agent result {}. Check local storage.", result.id());
        try {
          wait(5000);
        } catch (final InterruptedException interrupted) {
          Thread.currentThread().interrupt();
          throw new UncheckedIOException(failure);
        }
      }
    }
  }

  synchronized RunSnapshot inspect(UUID id) throws IOException {
    final ManagedRun run = active.get(id);
    return run == null ? store.read(id).orElseGet(() -> RunSnapshot.unknown(id)) : run.live();
  }

  synchronized List<RunReceiptDbo> outstanding() throws IOException {
    return store.pending();
  }

  synchronized CompletableFuture<Delivery> steer(UUID id, SteeringChannel.Post post) {
    final ManagedRun run = active.get(id);
    return run == null ? CompletableFuture.completedFuture(Delivery.REJECTED) : run.send(post);
  }

  synchronized void cancel(UUID id) {
    Optional.ofNullable(active.get(id)).ifPresent(run -> run.cancel(State.CANCELLED));
  }

  synchronized void acknowledge(UUID id) throws IOException {
    store.acknowledge(id);
    repositoryBytes.remove(id);
  }

  synchronized void confirmStopped(UUID id, String board, TicketId ticket) throws IOException {
    if (active.containsKey(id)) {
      throw new IllegalStateException("Run is still active.");
    }
    store.confirmStopped(id, board, ticket);
  }

  synchronized void drain() throws InterruptedException {
    draining = true;
    while (!active.isEmpty()) {
      wait();
    }
  }
}
