package org.tubalabs.canai.integration.ai;

import lombok.Builder;
import org.tubalabs.canai.tools.MetadataText;

@Builder(toBuilder = true)
public record EngineChoice(String harness, AIModel mode, AIEffort effort) {
  public EngineChoice {
    if (harness != null && !MetadataText.singleLine(harness)) {
      throw new IllegalArgumentException("Harness ID must be a single line.");
    }
    harness = harness == null || harness.isBlank() ? null : harness.strip();
  }

  public EngineChoice(AIModel mode, AIEffort effort) {
    this(null, mode, effort);
  }
}
