package org.tubalabs.canai.board.ticket.actions;

import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;

/** The version and relevant fields displayed when an action was offered. */
public record TicketActionState(
    long version,
    TicketStatus status,
    Optional<TicketSubState> substate,
    int responseVersion,
    TicketPriority priority,
    boolean ready) {
  boolean matchesLifecycle(TicketMetadata current) {
    return version > 0 && version <= current.version() && status == current.status()
        && substate.equals(current.ticketSubState())
        && responseVersion == current.responseVersion();
  }
}
