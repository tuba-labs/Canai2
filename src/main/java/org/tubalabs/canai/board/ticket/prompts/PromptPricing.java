package org.tubalabs.canai.board.ticket.prompts;

import java.math.BigDecimal;
import java.util.List;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Plain decimals retain exact USD amounts through the YAML metadata tree. */
public record PromptPricing(String inputPerMillion, String cachedPerMillion,
                            String outputPerMillion, String usd) {
  public PromptPricing {
    for (final String amount : List.of(inputPerMillion, cachedPerMillion, outputPerMillion, usd)) {
      if (amount.length() > 256 || !amount.matches("[0-9]+(?:\\.[0-9]+)?")) {
        throw new IllegalArgumentException("Invalid prompt price.");
      }
    }
  }

  public PromptPricing(TokenCost rates, TokenUsage usage) {
    this(perMillion(rates.costPerInputToken()), perMillion(rates.costPerCachedToken()),
        perMillion(rates.costPerOutputToken()), rates.estimate(usage).toPlainString());
  }

  public TokenCost rates() {
    return TokenCost.perMillion(new BigDecimal(inputPerMillion), new BigDecimal(cachedPerMillion),
        new BigDecimal(outputPerMillion));
  }

  private static String perMillion(BigDecimal rate) {
    return rate.movePointRight(6).stripTrailingZeros().toPlainString();
  }
}
