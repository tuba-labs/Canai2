package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.ticket.prompts.PromptPricing;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Response;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseService;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Reuse rates within one board render, including across retries. */
@RequiredArgsConstructor
@Slf4j
public final class TicketCostEstimator implements TicketPromptResponseService.Pricing {
  private final ModelPricingService pricing;
  private final Map<EngineChoice, Optional<TokenCost>> rates = new HashMap<>();

  public Optional<PromptPricing> estimate(TicketPromptExchange exchange) {
    return exchange.response().flatMap(response -> response.pricing().or(() ->
        response.tokenUse().flatMap(usage -> estimate(exchange.request().requestedEngine(),
            response.usedEngine(), usage))));
  }

  @Override
  public Optional<PromptPricing> estimate(EngineChoice requested, Optional<EngineChoice> actual,
      TokenUsage usage) {
    if (usage.cachedInputTokens().orElse(0) > usage.inputTokens()) {
      return Optional.empty();
    }
    final EngineChoice used = actual.orElse(requested);
    final EngineChoice key = new EngineChoice(
        used.harness() == null ? requested.harness() : used.harness(),
        used.mode() == null ? requested.mode() : used.mode(), null);
    return rates.computeIfAbsent(key, this::load).map(rate -> new PromptPricing(rate, usage));
  }

  public Estimate estimate(List<TicketPromptExchange> history) {
    BigDecimal total = BigDecimal.ZERO;
    long input = 0;
    long cached = 0;
    long output = 0;
    int priced = 0;
    int reported = 0;
    int cacheReports = 0;
    boolean assumedUncached = false;
    boolean retrospective = false;
    for (final TicketPromptExchange exchange : history) {
      final Optional<TokenUsage> usage = exchange.response().flatMap(Response::tokenUse);
      if (usage.isEmpty()) {
        continue;
      }
      final TokenUsage tokens = usage.orElseThrow();
      reported++;
      input += tokens.inputTokens();
      if (tokens.cachedInputTokens().isPresent()) {
        cacheReports++;
        cached += tokens.cachedInputTokens().getAsLong();
      }
      output += tokens.outputTokens();
      final Optional<PromptPricing> price = estimate(exchange);
      if (price.isPresent()) {
        assumedUncached |= tokens.cachedInputTokens().isEmpty();
        retrospective |= exchange.response().flatMap(Response::pricing).isEmpty();
        total = total.add(new BigDecimal(price.orElseThrow().usd()));
        priced++;
      }
    }
    return new Estimate(priced == 0 ? Optional.empty() : Optional.of(total),
        priced < history.size(), retrospective, assumedUncached, reported, cacheReports,
        input, cached, output);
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

  public record Estimate(Optional<BigDecimal> usd, boolean partial, boolean retrospective,
                         boolean assumedUncached, int reported, int cacheReports, long inputTokens,
                         long cachedInputTokens, long outputTokens) {
  }
}
