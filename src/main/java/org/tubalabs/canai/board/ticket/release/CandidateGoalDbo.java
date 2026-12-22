package org.tubalabs.canai.board.ticket.release;

import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

public record CandidateGoalDbo(TicketId ticketId, UUID id, TicketId member, UUID goal,
                               String text) implements TicketChild {
}
