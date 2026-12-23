package org.tubalabs.canai.http;

import java.text.NumberFormat;
import java.util.Locale;
import java.util.Optional;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.board.data.TicketUsage;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.investigation.InvestigationUsage;
import org.tubalabs.canai.board.investigation.InvestigationUsage.Attempt;
import org.tubalabs.canai.integration.ai.TokenCharges;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Share model rates across the board, keeping each interview subtotal independent. */
public final class InvestigationMetrics {
  private final TicketCostEstimator estimator;

  public InvestigationMetrics(ModelPricingService pricing) {
    estimator = new TicketCostEstimator(pricing);
  }

  BoardCost cost(InvestigationUsage investigation) {
    return BoardCost.from(summarize(investigation));
  }

  public String interview(InvestigationUsage interview) {
    final TicketUsage usage = summarize(interview);
    if (usage.attempts() == 0) {
      return "Usage pending";
    }
    if (usage.tokens().isEmpty()) {
      return "Usage unavailable";
    }
    final TokenUsage measured = usage.tokens().orElseThrow();
    final long tokens = measured.inputTokens() + measured.outputTokens();
    final String count = NumberFormat.getIntegerInstance(Locale.US).format(tokens)
        + (tokens == 1 ? " token" : " tokens");
    final String partial = usage.reported() == usage.attempts() ? "" : " (partial)";
    final String cost = usage.priced() == usage.attempts()
        ? "~" + TicketCost.total(usage.usd().orElseThrow().total()) : "Cost unavailable";
    return count + partial + " · " + cost;
  }

  private TicketUsage summarize(InvestigationUsage usage) {
    return TicketUsage.summarize(usage.attempts().stream()
        .map(this::estimate).toList());
  }

  private Run estimate(Attempt attempt) {
    return new Run(attempt.usage(), estimator.charges(attempt.engine(), attempt.usage()));
  }

  private record Run(Optional<TokenUsage> tokens, Optional<TokenCharges> usd)
      implements TicketUsage.Run {
    @Override
    public boolean retrospective() {
      return usd.isPresent();
    }
  }
}
