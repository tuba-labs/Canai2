package org.tubalabs.canai.board.ticket.actions;

import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketMetadata;

public interface TicketAction {
  String id();

  boolean isAvailable(TicketMetadata ticket);

  boolean fieldUnchanged(TicketActionState shown, TicketMetadata current);

  TicketDbo apply(TicketDbo ticket, String value);
}
