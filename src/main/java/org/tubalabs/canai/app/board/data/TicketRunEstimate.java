package org.tubalabs.canai.app.board.data;

import java.util.Optional;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.integration.ai.TokenCharges;

public record TicketRunEstimate(TicketPromptExchange exchange, Optional<TokenCharges> usd) {
}
