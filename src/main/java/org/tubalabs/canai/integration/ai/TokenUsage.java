package org.tubalabs.canai.integration.ai;

import java.util.OptionalLong;
import lombok.NonNull;

public record TokenUsage(
    long inputTokens,
    @NonNull OptionalLong cachedInputTokens,
    long outputTokens) {
}
