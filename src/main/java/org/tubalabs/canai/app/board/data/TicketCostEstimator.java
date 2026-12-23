package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.ticket.prompts.PromptPricing;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseService;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.TokenCharges;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Reuse rates within one board render, including across retries. */
@RequiredArgsConstructor
@Slf4j
public final class TicketCostEstimator implements TicketPromptResponseService.Pricing {
  private final ModelPricingService pricing;
  private final Map<EngineChoice, Optional<TokenCost>> rates = new HashMap<>();

  private TicketRunEstimate estimate(TicketPromptExchange exchange) {
    final Optional<PromptPricing> price = exchange.response().flatMap(response ->
        response.tokenUse().filter(usage -> usage.uncachedInputTokens() >= 0)
            .flatMap(usage -> response.pricing().or(() -> estimate(
                exchange.request().requestedEngine(), response.usedEngine(), usage))));
    return new TicketRunEstimate(exchange, price);
  }

  @Override
  public Optional<PromptPricing> estimate(EngineChoice requested, Optional<EngineChoice> actual,
      TokenUsage usage) {
    return rate(requested, actual, usage).map(rate -> new PromptPricing(rate, usage));
  }

  /** Investigations have recorded engines and usage but no saved price snapshots. */
  public Optional<TokenCharges> charges(Optional<EngineChoice> engine, Optional<TokenUsage> usage) {
    try {
      return usage.flatMap(tokens -> engine
          .flatMap(choice -> rate(choice, Optional.empty(), tokens))
          .map(rate -> rate.breakdown(tokens)));
    } catch (final IllegalArgumentException unavailable) {
      return Optional.empty();
    }
  }

  private Optional<TokenCost> rate(EngineChoice requested, Optional<EngineChoice> actual,
      TokenUsage usage) {
    if (usage.uncachedInputTokens() < 0) {
      return Optional.empty();
    }
    final EngineChoice used = actual.orElse(requested);
    final EngineChoice key = new EngineChoice(
        used.harness() == null ? requested.harness() : used.harness(),
        used.mode() == null ? requested.mode() : used.mode(), null);
    return rates.computeIfAbsent(key, this::load);
  }

  public List<TicketRunEstimate> estimateRuns(List<TicketPromptExchange> history) {
    return history.stream().map(this::estimate).toList();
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
