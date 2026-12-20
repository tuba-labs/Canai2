package org.tubalabs.canai.integration.ai.activity;

import lombok.Builder;
import lombok.NonNull;

/** Half-open offsets from the harness clock. Resource waits leave gaps between intervals. */
@Builder(toBuilder = true)
public record ActivityInterval(long startMs, long endMs, @NonNull AgentActivity activity,
                               @NonNull Source source) {
  public enum Source {
    REPORTED, MEASURED, UNREPORTED
  }

  public ActivityInterval {
    if (startMs < 0 || endMs <= startMs
        || source == Source.MEASURED && activity != AgentActivity.RUNNING_TESTS
        || source == Source.UNREPORTED && activity != AgentActivity.OTHER) {
      throw new IllegalArgumentException("Invalid agent activity interval.");
    }
  }

  public long durationMs() {
    return endMs - startMs;
  }
}
