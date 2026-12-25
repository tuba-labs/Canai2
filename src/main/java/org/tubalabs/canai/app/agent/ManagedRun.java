package org.tubalabs.canai.app.agent;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.app.agent.RunSnapshot.State;
import org.tubalabs.canai.integration.ai.AgentExitException;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.HarnessSteering.Delivery;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.ai.RunCounters;
import org.tubalabs.canai.integration.ai.RunUsage;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer;

@RequiredArgsConstructor
final class ManagedRun {
  private final RunReceiptDbo receipt;
  private final HarnessRun run;
  private final Optional<McpConnection> connection;
  private final PreparationTimer timer;
  private final RunCounters counters;
  private final SteeringChannel steering;
  private State stopping;

  CompletableFuture<Delivery> send(SteeringChannel.Post post) {
    return steering.send(post);
  }

  RunSnapshot live() {
    return new RunSnapshot(receipt.id(), receipt.deadline(), State.ACTIVE, run.progress(),
        run.activity(), RunMeasurement.read(run), Optional.empty(), OptionalInt.empty(), null,
        timer.startup(run.firstModelRequest()), RunUsage.EMPTY, steering.state());
  }

  synchronized void cancel(State reason) {
    if (stopping == null && !run.completion().toCompletableFuture().isDone()) {
      stopping = reason;
      steering.close();
      run.cancel();
    }
  }

  RunSnapshot finish() {
    final CompletableFuture<HarnessResult> completion = run.completion().toCompletableFuture();
    try {
      final long budget = Duration.between(Instant.now(), receipt.deadline()).toMillis();
      return terminal(State.SUCCEEDED, completion.get(budget, TimeUnit.MILLISECONDS), null);
    } catch (final TimeoutException | InterruptedException timeout) {
      cancel(State.TIMEOUT);
      completion.handle((result, failure) -> null).join();
      return terminal(State.TIMEOUT, null, null);
    } catch (final ExecutionException | RuntimeException failure) {
      return terminal(State.FAILED, null, failure);
    } finally {
      connection.ifPresent(McpConnection::close);
    }
  }

  private synchronized RunSnapshot terminal(State outcome, HarnessResult result, Throwable error) {
    steering.close();
    final State state = stopping == null ? outcome : stopping;
    return new RunSnapshot(receipt.id(), receipt.deadline(), state, OptionalInt.empty(),
        Optional.empty(), RunMeasurement.read(run), Optional.ofNullable(result), exit(error),
        Instant.now(), timer.startup(run.firstModelRequest()), counters.snapshot(),
        steering.state());
  }

  private static OptionalInt exit(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof AgentExitException exit) {
        return OptionalInt.of(exit.exitCode());
      }
    }
    return OptionalInt.empty();
  }
}
