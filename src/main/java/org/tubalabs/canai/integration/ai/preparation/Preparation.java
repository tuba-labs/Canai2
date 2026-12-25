package org.tubalabs.canai.integration.ai.preparation;

import java.time.Instant;
import java.util.Map;
import lombok.Builder;
import lombok.NonNull;

/** Independent observations in milliseconds. Missing phases have no entry, even on failure. */
@Builder(toBuilder = true)
public record Preparation(@NonNull Instant started, @NonNull String operation,
                          @NonNull Mode mode, @NonNull Map<Phase, Long> milliseconds) {
  public Preparation {
    if ("MICRO_IMPLEMENTATION".equals(operation)) {
      operation = "IMPLEMENTATION";
    }
    milliseconds = Map.copyOf(milliseconds);
    if (operation.isBlank() || milliseconds.values().stream().anyMatch(value -> value < 0)) {
      throw new IllegalArgumentException("Invalid preparation measurement.");
    }
  }

  public enum Mode {
    FRESH, RESUMED, NEW_CHAT, FOLLOW_UP, OTHER
  }

  public enum Phase {
    MESSAGE, SCHEDULING, FETCH, SYNC, WORKSPACE, CHECKOUT, SETUP, CLASSIFICATION, PROMPT,
    CAPACITY, FIRST_INVOCATION, INVOCATION, LAUNCH, STARTUP, MODEL_REQUEST
  }
}
