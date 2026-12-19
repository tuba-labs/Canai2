package org.tubalabs.canai.board.ticket.evidence;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;

public record TicketSummary(TicketId id, String title, TicketType type, TicketStatus status,
                            Optional<TicketSubState> substate, List<String> categories,
                            Optional<OffsetDateTime> completed, Closure closure) {
  public enum Closure {
    ACTIVE, COMPLETED, REVERTED, CANCELED, ARCHIVED_FAILURE, RELEASE_ACCEPTED,
    RELEASE_ABANDONED, UNKNOWN
  }
}
