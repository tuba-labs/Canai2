package org.tubalabs.canai.app.board.data;

import java.util.Optional;
import org.tubalabs.canai.board.ticket.prompts.PromptPricing;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Response;
import org.tubalabs.canai.integration.ai.TokenCharges;
import org.tubalabs.canai.integration.ai.TokenUsage;

public record TicketRunEstimate(TicketPromptExchange exchange, Optional<PromptPricing> pricing)
    implements TicketUsage.Run {
  @Override
  public Optional<TokenUsage> tokens() {
    return exchange.response().flatMap(Response::tokenUse);
  }

  @Override
  public Optional<TokenCharges> usd() {
    return pricing.flatMap(price -> tokens()
        .map(usage -> price.rates().breakdown(usage)));
  }

  @Override
  public boolean retrospective() {
    return pricing.isPresent() && exchange.response().flatMap(Response::pricing).isEmpty();
  }
}
