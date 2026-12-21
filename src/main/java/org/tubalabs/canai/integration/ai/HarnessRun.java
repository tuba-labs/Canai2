package org.tubalabs.canai.integration.ai;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import org.tubalabs.canai.integration.ai.activity.LiveActivity;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;

public interface HarnessRun {
  /** Completes after execution and output capture, with an AgentException on execution failure. */
  CompletionStage<HarnessResult> completion();

  /** Waits for a reply. The caller owns cancellation and cleanup on failure. */
  static HarnessResult await(HarnessRun run, Duration timeout) {
    try {
      return run.completion().toCompletableFuture().get(timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AgentException("Harness execution interrupted.", e);
    } catch (final ExecutionException | CancellationException e) {
      if (e.getCause() instanceof ForkUnavailableException rejected) {
        throw rejected;
      }
      throw new AgentException("Harness execution failed.", e);
    } catch (final TimeoutException e) {
      throw new AgentException(
          "The harness timed out after " + timeout.toSeconds() + " seconds.", e);
    }
  }

  /** Requests a stop. Repeated calls are safe. Completion reports cancellation after shutdown. */
  void cancel();

  /** Observe cumulative usage for this run only, including any total already reported. */
  default void onUsage(Consumer<TokenUsage> observer) {
    // Completion-only harnesses supply usage through HarnessResult.
  }

  /** Latest reported percentage for this attempt. Only completion determines its outcome. */
  default OptionalInt progress() {
    return OptionalInt.empty();
  }

  /** Earliest provider sampling start observed for this invocation. */
  default Optional<Instant> firstModelRequest() {
    return Optional.empty();
  }

  /** Measured time through completion or the caller's timeout, when supported. */
  default Optional<RunTiming> timing() {
    return Optional.empty();
  }

  default Optional<LiveActivity> activity() {
    return Optional.empty();
  }

  default Optional<RunMeasurement> measurement() {
    return Optional.empty();
  }

  default Optional<ProcessHandle> process() {
    return Optional.empty();
  }
}
