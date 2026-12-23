package org.tubalabs.canai.http;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Optional;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.investigation.InterviewUsage;
import org.tubalabs.canai.board.ticket.prompts.PromptPricing;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Share rates for one render and round only the complete interview estimate. */
public final class InterviewMetrics {
  private final TicketCostEstimator estimator;

  public InterviewMetrics(ModelPricingService pricing) {
    estimator = new TicketCostEstimator(pricing);
  }

  public String format(InterviewUsage interview) {
    if (interview.attempts().isEmpty()) {
      return "Usage pending";
    }
    long tokens = 0;
    int measured = 0;
    int priced = 0;
    BigDecimal total = BigDecimal.ZERO;
    for (final InterviewUsage.Attempt attempt : interview.attempts()) {
      if (attempt.usage().isEmpty()) {
        continue;
      }
      final TokenUsage usage = attempt.usage().orElseThrow();
      tokens += usage.inputTokens() + usage.outputTokens();
      measured++;
      final Optional<PromptPricing> price = price(attempt, usage);
      if (price.isPresent()) {
        total = total.add(new BigDecimal(price.orElseThrow().usd()));
        priced++;
      }
    }
    if (measured == 0) {
      return "Usage unavailable";
    }
    final String count = NumberFormat.getIntegerInstance(Locale.US).format(tokens)
        + (tokens == 1 ? " token" : " tokens");
    final String partial = measured == interview.attempts().size() ? "" : " (partial)";
    final String cost = priced == interview.attempts().size()
        ? "~" + TicketCost.total(total) : "Cost unavailable";
    return count + partial + " · " + cost;
  }

  private Optional<PromptPricing> price(InterviewUsage.Attempt attempt, TokenUsage usage) {
    try {
      return attempt.engine()
          .flatMap(engine -> estimator.estimate(engine, Optional.empty(), usage));
    } catch (final IllegalArgumentException unavailable) {
      return Optional.empty();
    }
  }
}
