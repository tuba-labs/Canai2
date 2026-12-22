package org.tubalabs.canai.board.ticket.release;

import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

public record CandidateTicketDbo(TicketId ticketId, UUID id, TicketId member, String title,
                                 boolean aiTests, int goals, String history) implements TicketChild {
}
