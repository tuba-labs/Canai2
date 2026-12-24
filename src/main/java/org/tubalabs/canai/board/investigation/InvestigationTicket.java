package org.tubalabs.canai.board.investigation;

import org.tubalabs.canai.board.ticket.TicketId;

/** Server-resolved reference and prompt evidence captured together on first send. */
public record InvestigationTicket(TicketId id, boolean privateTicket, String text,
                                  String knowledgeRevision) {
}
