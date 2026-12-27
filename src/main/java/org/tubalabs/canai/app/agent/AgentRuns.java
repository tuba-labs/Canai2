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
import java.util.function.UnaryOperator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.agent.RunSnapshot.State;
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
  private final Map<UUID, CallSession> calls = new HashMap<>();
  private final Map<UUID, Integer> repositoryBytes = new HashMap<>();
  private boolean draining;

  Harness harness(String id) {
    return harnesses.find(id).filter(Harness::enabled).orElseThrow();
  }

  synchronized RunSnapshot open(CallRequest input, String endpoint, String token,
      UnaryOperator<String> interact) {
    final RunSubmission submission = input.run();
    final UUID id = submission.id();
    if (draining || calls.containsKey(id) || active.containsKey(id) || store.reserved(id)) {
      throw new IllegalStateException("Unavailable invocation.");
    }
    final CallSession call = new CallSession(input, endpoint, token, interact);
    final RunReceiptDbo receipt = new RunReceiptDbo(id, "", "", "",
        Instant.now().plus(submission.timeout()));
    final ManagedRun run;
    try {
      run = launch(call.invocation(input), receipt, new PreparationTimer(), call.steering,
          call.connection, false);
    } catch (final RuntimeException failure) {
      call.connection.ifPresent(McpConnection::close);
      throw failure;
    }
    calls.put(id, call);
    return monitor(run, id);
  }

  synchronized CallSession call(UUID id) {
    return Optional.ofNullable(calls.get(id)).orElseThrow();
  }

  synchronized List<String> pendingCalls() {
    return calls.values().stream().filter(call -> call.detached)
        .map(call -> call.continuation).toList();
  }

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
      final HarnessRequest original = submission.invocation();
      final SteeringChannel steering = new SteeringChannel(message -> {});
      final HarnessRequest request = submission.steering()
          ? original.toBuilder().responseText(Optional.of(steering)).build() : original;
      final Optional<McpConnection> connection = submission.mcp().isPresent()
          ? Optional.of(connect.apply(submission)) : Optional.empty();
      run = launch(request, receipt, timer, steering, connection, true);
    } catch (final RuntimeException failed) {
      final RunSnapshot result = new RunSnapshot(id, receipt.deadline(), State.START_FAILED,
          OptionalInt.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
          OptionalInt.empty(), Instant.now(), timer.startup(Optional.empty()));
      store.complete(result);
      return result;
    }
    return monitor(run, id);
  }

  private RunSnapshot monitor(ManagedRun run, UUID id) {
    active.put(id, run);
    Thread.startVirtualThread(() -> save(run.finish()));
    return run.live();
  }

  private ManagedRun launch(HarnessRequest request, RunReceiptDbo receipt, PreparationTimer timer,
      SteeringChannel steering, Optional<McpConnection> connection, boolean durable) {
    try {
      final HarnessRun run = timer.launch(harness(request.choice().harness()),
          connection.map(request::withMcp).orElse(request));
      try {
        final Optional<ProcessHandle> child = run.process();
        if (durable && child.isPresent()) {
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
        final CallSession call = calls.get(result.id());
        if (call == null) {
          store.complete(result);
        } else {
          call.result = result;
        }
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
    if (run == null && calls.containsKey(id)) {
      return call(id).result;
    }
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
    if (calls.containsKey(id)) {
      if (active.containsKey(id)) {
        throw new IllegalStateException("Cannot release an active call.");
      }
      calls.remove(id);
    } else {
      store.acknowledge(id);
    }
    repositoryBytes.remove(id);
  }

  synchronized void confirmStopped(UUID id, String board, String ticket) throws IOException {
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
