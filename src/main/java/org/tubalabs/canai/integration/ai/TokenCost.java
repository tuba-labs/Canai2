package org.tubalabs.canai.integration.ai;

import java.math.BigDecimal;

public record TokenCost(BigDecimal costPerInputToken,
                        BigDecimal costPerCachedToken,
                        BigDecimal costPerOutputToken) {
  public static TokenCost perMillion(BigDecimal input, BigDecimal cached, BigDecimal output) {
    return new TokenCost(input.movePointLeft(6), cached.movePointLeft(6), output.movePointLeft(6));
  }

  public BigDecimal estimate(TokenUsage usage) {
    final long cached = usage.cachedInputTokens().orElse(0);
    return costPerInputToken.multiply(BigDecimal.valueOf(usage.inputTokens() - cached))
        .add(costPerCachedToken.multiply(BigDecimal.valueOf(cached)))
        .add(costPerOutputToken.multiply(BigDecimal.valueOf(usage.outputTokens())));
  }
}
