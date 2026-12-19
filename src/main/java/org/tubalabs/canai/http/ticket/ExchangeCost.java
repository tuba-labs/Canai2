package org.tubalabs.canai.http.ticket;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.board.ticket.prompts.PromptPricing;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Response;
import org.tubalabs.canai.http.TicketCost;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.TokenUsage;

record ExchangeCost(String amount, String basis, List<Charge> charges, boolean assumedUncached) {
  static ExchangeCost from(TicketPromptExchange exchange, TicketCostEstimator prices) {
    final Optional<TokenUsage> usage = exchange.response().flatMap(Response::tokenUse);
    if (usage.isEmpty()) {
      return new ExchangeCost("Unknown", "Token usage unknown.", List.of(), false);
    }
    final TokenUsage tokens = usage.orElseThrow();
    final Optional<PromptPricing> price = prices.estimate(exchange);
    final String input = count(tokens.inputTokens());
    final String cached = tokens.cachedInputTokens().isPresent()
        ? count(tokens.cachedInputTokens().getAsLong()) : "Unknown";
    final String output = count(tokens.outputTokens());
    if (price.isEmpty()) {
      final String reason = tokens.cachedInputTokens().orElse(0) > tokens.inputTokens()
          ? "Cached input exceeds total input." : "Pricing unknown.";
      return new ExchangeCost("Unknown", reason, List.of(new Charge("Input", input),
          new Charge("Cached input", cached), new Charge("Output", output)), false);
    }
    final PromptPricing snapshot = price.orElseThrow();
    final TokenCost rates = snapshot.rates();
    final String basis = exchange.response().flatMap(Response::pricing).isPresent()
        ? "Saved pricing" : "Retrospective estimate at current rates";
    return new ExchangeCost(TicketCost.exact(new BigDecimal(snapshot.usd())), basis, List.of(
        new Charge("Input", input, snapshot.inputPerMillion(),
            TicketCost.exact(rates.input(tokens))),
        new Charge("Cached input", cached, snapshot.cachedPerMillion(),
            TicketCost.exact(rates.cached(tokens))),
        new Charge("Output", output, snapshot.outputPerMillion(),
            TicketCost.exact(rates.output(tokens)))), tokens.cachedInputTokens().isEmpty());
  }

  private static String count(long tokens) {
    return String.format(Locale.ENGLISH, "%,d", tokens);
  }

  record Charge(String label, String tokens, String rate, String cost) {
    Charge(String label, String tokens) {
      this(label, tokens, "Unknown", "Unknown");
    }
  }
}
