package org.tubalabs.canai.integration.ai;

import java.util.OptionalLong;
import lombok.NonNull;

/** Exclusive wall times for one harness attempt. Provider inference is a separate measurement. */
public record RunTiming(
    long elapsedMs,
    long testMs,
    long commandMs,
    @NonNull OptionalLong modelMs,
    @NonNull OptionalLong inferenceMs) {

  public RunTiming {
    if (elapsedMs < 0 || testMs < 0 || testMs > elapsedMs
        || commandMs < 0 || commandMs > elapsedMs - testMs
        || modelMs.orElse(0) < 0 || modelMs.orElse(0) > elapsedMs - testMs - commandMs
        || inferenceMs.orElse(0) < 0) {
      throw new IllegalArgumentException("Invalid harness duration.");
    }
  }

  public long otherMs() {
    return elapsedMs - testMs - commandMs - modelMs.orElse(0);
  }
}
