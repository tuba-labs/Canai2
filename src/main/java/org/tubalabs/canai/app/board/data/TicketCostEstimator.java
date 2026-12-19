package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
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
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Reuse rates within one board render, including across retries. */
@RequiredArgsConstructor
@Slf4j
public final class TicketCostEstimator {
  private final ModelPricingService pricing;
  private final Map<EngineChoice, Optional<TokenCost>> rates = new HashMap<>();

  public Estimate estimate(List<TicketPromptExchange> history) {
    BigDecimal total = BigDecimal.ZERO;
    long input = 0;
    long cached = 0;
    long output = 0;
    int priced = 0;
    boolean assumedUncached = false;
    for (final TicketPromptExchange exchange : history) {
      final Optional<TokenUsage> usage = exchange.response().flatMap(Response::tokenUse);
      if (usage.isEmpty()) {
        continue;
      }
      final TokenUsage tokens = usage.orElseThrow();
      final Optional<TokenCost> rate = rates.computeIfAbsent(engine(exchange), this::load);
      if (rate.isEmpty() || tokens.cachedInputTokens().orElse(0) > tokens.inputTokens()) {
        continue;
      }
      assumedUncached |= tokens.cachedInputTokens().isEmpty();
      total = total.add(rate.orElseThrow().estimate(tokens));
      input += tokens.inputTokens();
      cached += tokens.cachedInputTokens().orElse(0);
      output += tokens.outputTokens();
      priced++;
    }
    return new Estimate(priced == 0 ? Optional.empty()
        : Optional.of(total.setScale(2, RoundingMode.HALF_UP)), priced < history.size(),
        assumedUncached, input, cached, output);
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

  public record Estimate(Optional<BigDecimal> usd, boolean partial, boolean assumedUncached,
                         long inputTokens, long cachedInputTokens, long outputTokens) {
  }
}
