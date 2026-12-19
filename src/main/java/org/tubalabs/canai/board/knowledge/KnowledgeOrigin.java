package org.tubalabs.canai.board.knowledge;

import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;

/** The implementation producing this revision, independent of the later merge exchange. */
public record KnowledgeOrigin(TicketId ticketId, UUID exchange, String source) {
}
