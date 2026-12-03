package org.tubalabs.canai.board.ticket.actions;

import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;

@RequiredArgsConstructor
public abstract class StatusRestrictedAction implements TicketAction {

  private final Set<TicketStatus> status;

  @Override
  public boolean isAvailable(TicketMetadata ticket) {
    return status.contains(ticket.status());
  }
}
