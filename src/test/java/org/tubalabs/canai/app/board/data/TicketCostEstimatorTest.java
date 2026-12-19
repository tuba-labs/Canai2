package org.tubalabs.canai.app.board.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Request;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Response;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

class TicketCostEstimatorTest {
  @Test
  void keepsUsageWhenRatesCannotBeReadAndReusesEachModelsRatesAcrossRetries() throws IOException {
    final ModelPricingService pricing = mock(ModelPricingService.class);
    when(pricing.cost("codex", "old")).thenThrow(new IOException("Unreadable rates"));
    when(pricing.cost("codex", "new")).thenReturn(Optional.of(TokenCost.perMillion(
        BigDecimal.TEN, BigDecimal.ONE, BigDecimal.TEN)));
    final TicketCostEstimator estimator = new TicketCostEstimator(pricing);
    final List<TicketRunEstimate> runs = estimator.estimateRuns(List.of(
        exchange("old", new TokenUsage(1000, OptionalLong.of(800), 100)),
        exchange("new", new TokenUsage(700, OptionalLong.empty(), 0)),
        exchange("new", new TokenUsage(300, OptionalLong.empty(), 0))));
    final TicketUsage total = TicketUsage.summarize(runs);
    assertThat(total.tokens()).contains(new TokenUsage(2000, OptionalLong.of(800), 100));
    assertThat(total.assumedUncached()).isTrue();
    assertThat(total.partial()).isTrue();
    assertThat(total.usd().orElseThrow().total()).isEqualByComparingTo("0.01");
    verify(pricing).cost("codex", "new");
  }

  @Test
  void preservesInputAndOutputWithoutPricingAnImpossibleCacheSplit() {
    final TicketCostEstimator estimator = new TicketCostEstimator(mock(ModelPricingService.class));
    final TicketUsage total = TicketUsage.summarize(estimator.estimateRuns(List.of(
        exchange("old", new TokenUsage(100, OptionalLong.of(101), 20)))));
    assertThat(total.tokens()).contains(new TokenUsage(100, OptionalLong.empty(), 20));
    assertThat(total.invalidCache()).isTrue();
    assertThat(total.usd()).isEmpty();
  }

  private static TicketPromptExchange exchange(String model, TokenUsage tokens) {
    final TicketId ticket = new TicketId("CA-261219-ABC234");
    final UUID id = UUID.randomUUID();
    final OffsetDateTime time = OffsetDateTime.parse("2026-12-19T12:00:00Z");
    final EngineChoice requested = new EngineChoice("codex", null, null);
    final EngineChoice actual = new EngineChoice(new AIModel(model), null);
    return new TicketPromptExchange(new Request(ticket, id, PromptType.DESIGN, requested, time,
        Optional.empty()), Optional.of(new Response(ticket, id, true, time, Optional.of(actual),
        Optional.of(tokens), Optional.empty(), Optional.empty(), Optional.empty())));
  }
}
