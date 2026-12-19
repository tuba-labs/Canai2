package org.tubalabs.canai.app.board.data;

import java.util.Optional;
import org.tubalabs.canai.board.ticket.prompts.PromptPricing;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Response;
import org.tubalabs.canai.integration.ai.TokenCharges;

public record TicketRunEstimate(TicketPromptExchange exchange, Optional<PromptPricing> pricing) {
  public Optional<TokenCharges> usd() {
    return pricing.flatMap(price -> exchange.response().flatMap(Response::tokenUse)
        .map(usage -> price.rates().breakdown(usage)));
  }

  public boolean retrospective() {
    return pricing.isPresent() && exchange.response().flatMap(Response::pricing).isEmpty();
  }
}
