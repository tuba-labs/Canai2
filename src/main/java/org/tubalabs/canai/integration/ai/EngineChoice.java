package org.tubalabs.canai.integration.ai;

import lombok.Builder;

@Builder(toBuilder = true)
public record EngineChoice(String harness, AIModel mode, AIEffort effort) {
  public EngineChoice {
    harness = harness == null || harness.isBlank() ? null : harness.strip();
  }

  public EngineChoice(AIModel mode, AIEffort effort) {
    this(null, mode, effort);
  }
}
