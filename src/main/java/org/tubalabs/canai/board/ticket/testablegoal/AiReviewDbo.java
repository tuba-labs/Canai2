package org.tubalabs.canai.board.ticket.testablegoal;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

/** One decision per reviewed implementation exchange. */
public record AiReviewDbo(TicketId ticketId, UUID id, String source, Decision decision,
                          String user, OffsetDateTime created, String comment)
    implements TicketChild {
  public enum Decision {
    REVISE, MERGE, CANCEL
  }
}
