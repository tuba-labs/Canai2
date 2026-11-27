package org.tubalabs.canai.board.ticket.actions.todo;

import java.util.Set;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketService;
import org.tubalabs.canai.board.ticket.TicketStatus;
import org.tubalabs.canai.board.ticket.actions.StatusRestrictedAction;

public class MakeReadyAction extends StatusRestrictedAction {
  private final TicketService ticketService;

  public MakeReadyAction(TicketService ticketService) {
    super(Set.of(TicketStatus.TODO, TicketStatus.TEST));
    this.ticketService = ticketService;
  }

  @Override
  public boolean isAvailable(TicketDbo dbo) {
    if (super.isAvailable(dbo)) {
      return !dbo.ready();
    }
    return false;
  }

  @Override
  public TicketDbo execute(TicketDbo dbo) {
    final TicketDbo build = dbo.toBuilder().ready(dbo.ready()).ready(true).build();
    ticketService.saveTicket(build);
    return build;
  }
}
