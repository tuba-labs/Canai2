package org.tubalabs.canai.integration.ai;

import java.util.Optional;
import java.util.UUID;
import lombok.NonNull;

public record HarnessResult(
    @NonNull String response,
    @NonNull Optional<EngineChoice> usedEngine,
    @NonNull Optional<TokenUsage> usage,
    @NonNull Optional<UUID> threadId,
    @NonNull Optional<ContextUsage> context) {
  public HarnessResult(String response, Optional<EngineChoice> usedEngine,
      Optional<TokenUsage> usage, Optional<UUID> threadId) {
    this(response, usedEngine, usage, threadId, Optional.empty());
  }

  public HarnessResult(String response, Optional<EngineChoice> usedEngine,
      Optional<TokenUsage> usage) {
    this(response, usedEngine, usage, Optional.empty());
  }
}
