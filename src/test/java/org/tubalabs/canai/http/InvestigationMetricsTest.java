package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.investigation.InvestigationUsage;
import org.tubalabs.canai.board.investigation.InvestigationUsage.Attempt;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.TokenUsage;

class InvestigationMetricsTest {
  private final ModelPricingService pricing = mock(ModelPricingService.class);
  private final InvestigationMetrics metrics = new InvestigationMetrics(pricing);

  @Test
  void showsKnownChargesAndLabelsUnpricedRunsOnTheBoard() throws IOException {
    when(pricing.cost("fixture", "first")).thenReturn(Optional.of(TokenCost.perMillion(
        BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ONE)));
    final BoardCost cost = metrics.cost(new InvestigationUsage(List.of(measured("first"),
        measured("unknown"))));
    assertThat(cost.amount()).isEqualTo("$0.10 partial");
    assertThat(cost.tooltip()).contains("Reported tokens: 22,000", "Cached input: Not reported",
        "Partial estimate covers 1 of 2 runs.", "Model pricing unavailable for some runs.");
  }

  @Test
  void pricesEachModelAndNeverPresentsAnIncompleteEstimateAsTheTotal() throws IOException {
    final Attempt first = measured("first");
    final Attempt second = measured("second");
    when(pricing.cost("fixture", "first")).thenReturn(Optional.of(TokenCost.perMillion(
        BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ONE)));
    when(pricing.cost("fixture", "second")).thenReturn(Optional.of(TokenCost.perMillion(
        BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.TEN)));
    assertThat(metrics.interview(new InvestigationUsage(List.of(first, second))))
        .isEqualTo("22,000 tokens · ~$0.12");
    assertThat(metrics.interview(new InvestigationUsage(List.of(first, measured("unknown")))))
        .isEqualTo("22,000 tokens · Cost unavailable");
    when(pricing.cost("fixture", "invalid")).thenThrow(new IllegalArgumentException());
    assertThat(metrics.interview(new InvestigationUsage(List.of(measured("invalid")))))
        .isEqualTo("11,000 tokens · Cost unavailable");
    final Attempt missing = new Attempt(Optional.empty(), Optional.empty());
    assertThat(metrics.interview(new InvestigationUsage(List.of(first, missing))))
        .isEqualTo("11,000 tokens (partial) · Cost unavailable");
  }

  private Attempt measured(String model) {
    return new Attempt(Optional.of(new EngineChoice("fixture", new AIModel(model), null)),
        Optional.of(new TokenUsage(10000, OptionalLong.empty(), 1000)));
  }
}
