package org.tubalabs.canai.integration.ai;

import java.util.Optional;
import java.util.concurrent.CompletionStage;

public interface HarnessRun {
  /** Completes after execution and output capture, with an AgentException on execution failure. */
  CompletionStage<HarnessResult> completion();

  /** Requests a stop. Repeated calls are safe. Completion reports cancellation after shutdown. */
  void cancel();

  default Optional<ProcessHandle> process() {
    return Optional.empty();
  }
}
