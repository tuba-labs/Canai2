package org.tubalabs.canai.integration.ai;

import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletionStage;

public interface HarnessRun {
  /** Completes after execution and output capture, with an AgentException on execution failure. */
  CompletionStage<HarnessResult> completion();

  /** Requests a stop. Repeated calls are safe. Completion reports cancellation after shutdown. */
  void cancel();

  /** Latest reported percentage for this attempt. Only completion determines its outcome. */
  default OptionalInt progress() {
    return OptionalInt.empty();
  }

  /** Measured time through completion or the caller's timeout, when supported. */
  default Optional<RunTiming> timing() {
    return Optional.empty();
  }

  default Optional<ProcessHandle> process() {
    return Optional.empty();
  }
}
