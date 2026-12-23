package org.tubalabs.canai.board.ticket;

import java.util.UUID;

/** Evidence of a committed operation. No conversation content or authority. */
public record PlanReceiptDbo(TicketId ticketId, UUID id, UUID plan, long version)
    implements TicketChild {
}
