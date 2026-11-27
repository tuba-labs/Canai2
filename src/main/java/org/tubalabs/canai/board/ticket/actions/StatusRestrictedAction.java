package org.tubalabs.canai.board.ticket.actions;

import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketStatus;

@RequiredArgsConstructor
public abstract class StatusRestrictedAction implements TicketAction {

  private final Set<TicketStatus> status;

  @Override
  public boolean isAvailable(TicketDbo dbo) {
    return status.contains(dbo.status());
  }
}
