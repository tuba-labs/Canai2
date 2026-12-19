package org.tubalabs.canai.integration.ai;

import java.math.BigDecimal;

public record TokenCost(BigDecimal costPerInputToken,
                        BigDecimal costPerCachedToken,
                        BigDecimal costPerOutputToken) {
  public static TokenCost perMillion(BigDecimal input, BigDecimal cached, BigDecimal output) {
    return new TokenCost(input.movePointLeft(6), cached.movePointLeft(6), output.movePointLeft(6));
  }

  public BigDecimal estimate(TokenUsage usage) {
    return input(usage).add(cached(usage)).add(output(usage));
  }

  public BigDecimal input(TokenUsage usage) {
    return costPerInputToken.multiply(BigDecimal.valueOf(
        usage.inputTokens() - usage.cachedInputTokens().orElse(0)));
  }

  public BigDecimal cached(TokenUsage usage) {
    return costPerCachedToken.multiply(BigDecimal.valueOf(usage.cachedInputTokens().orElse(0)));
  }

  public BigDecimal output(TokenUsage usage) {
    return costPerOutputToken.multiply(BigDecimal.valueOf(usage.outputTokens()));
  }
}
