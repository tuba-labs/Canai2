package org.tubalabs.canai.integration.ai;

import java.math.BigDecimal;

public record TokenCost(BigDecimal costPerInputToken,
                        BigDecimal costPerCachedToken,
                        BigDecimal costPerOutputToken) {
  public static TokenCost perMillion(BigDecimal input, BigDecimal cached, BigDecimal output) {
    return new TokenCost(input.movePointLeft(6), cached.movePointLeft(6), output.movePointLeft(6));
  }

  public BigDecimal estimate(TokenUsage usage) {
    return breakdown(usage).total();
  }

  public TokenCharges breakdown(TokenUsage usage) {
    return new TokenCharges(
        costPerInputToken.multiply(BigDecimal.valueOf(usage.uncachedInputTokens())),
        costPerCachedToken.multiply(BigDecimal.valueOf(usage.cachedInputTokens().orElse(0))),
        costPerOutputToken.multiply(BigDecimal.valueOf(usage.outputTokens())));
  }
}
