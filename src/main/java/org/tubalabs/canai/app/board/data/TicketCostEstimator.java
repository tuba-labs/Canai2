package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Response;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.TokenCharges;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Reuse rates within one board render, including across retries. */
@RequiredArgsConstructor
@Slf4j
public final class TicketCostEstimator {
  private final ModelPricingService pricing;
  private final Map<EngineChoice, Optional<TokenCost>> rates = new HashMap<>();

  public List<TicketRunEstimate> estimate(List<TicketPromptExchange> history) {
    return history.stream().map(this::estimate).toList();
  }

  private TicketRunEstimate estimate(TicketPromptExchange exchange) {
    final Optional<TokenUsage> usage = exchange.response().flatMap(Response::tokenUse);
    final Optional<TokenCharges> usd = usage.filter(tokens -> tokens.uncachedInputTokens() >= 0)
        .flatMap(tokens -> rates.computeIfAbsent(engine(exchange), this::load)
            .map(rate -> rate.breakdown(tokens)));
    return new TicketRunEstimate(exchange, usd);
  }

  private static EngineChoice engine(TicketPromptExchange exchange) {
    final EngineChoice requested = exchange.request().requestedEngine();
    final EngineChoice used = exchange.response().flatMap(Response::usedEngine).orElse(requested);
    return new EngineChoice(used.harness() == null ? requested.harness() : used.harness(),
        used.mode() == null ? requested.mode() : used.mode(), null);
  }

  private Optional<TokenCost> load(EngineChoice choice) {
    if (choice.harness() == null) {
      return Optional.empty();
    }
    try {
      return pricing.cost(choice.harness(), choice.mode() == null ? "" : choice.mode().modelName());
    } catch (final IOException e) {
      log.warn("Could not load pricing for {}", choice, e);
      return Optional.empty();
    }
  }
}
