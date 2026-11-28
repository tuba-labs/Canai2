package org.tubalabs.canai.integration.ai;

import java.math.BigDecimal;

public record TokenUse(int inputTokens,
                       int cachedInputTokens,
                       int outputTokens,
                       BigDecimal estimatedCostInput,
                       BigDecimal estimatedCostcachedInput,
                       BigDecimal estimatedCostcachedOutput) {
}
