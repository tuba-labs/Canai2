package org.tubalabs.canai.board.ticket.actions;

import org.tubalabs.canai.board.ticket.TicketDbo;

public interface TicketAction {
  default String id() {
    return getClass().getSimpleName();
  }

  boolean isAvailable(TicketDbo dbo);

  TicketDbo execute(TicketDbo dbo);
}
