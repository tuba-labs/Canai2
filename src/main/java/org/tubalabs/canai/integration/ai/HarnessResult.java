package org.tubalabs.canai.integration.ai;

import java.util.Optional;
import lombok.NonNull;

public record HarnessResult(
    @NonNull String response,
    @NonNull Optional<EngineChoice> usedEngine,
    @NonNull Optional<TokenUsage> usage) {
}
