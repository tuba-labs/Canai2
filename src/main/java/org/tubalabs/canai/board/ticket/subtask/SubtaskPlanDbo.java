package org.tubalabs.canai.board.ticket.subtask;

import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

public record SubtaskPlanDbo(TicketId ticketId, UUID id, String names) implements TicketChild {
  public static final UUID KEY = new UUID(0, 1);
}
