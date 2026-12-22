package org.tubalabs.canai.board.ticket.health;

import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

/** The accepted prompt exchange for one batch. Failed attempts have no receipt. */
public record HealthBatchDbo(TicketId ticketId, UUID id, int position) implements TicketChild {
}
