package org.tubalabs.canai.board.ticket.actions.todo;

import java.util.Set;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.actions.StatusRestrictedAction;
import org.tubalabs.canai.board.ticket.actions.TicketActionState;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;

@Component
public class SetReadyAction extends StatusRestrictedAction {
  public SetReadyAction() {
    super(Set.of(TicketStatus.TODO));
  }

  @Override
  public boolean isAvailable(TicketMetadata ticket) {
    return super.isAvailable(ticket)
        && (ticket.type().implementation() || ticket.type() == TicketType.TEST_FEATURE
            || ticket.type() == TicketType.MAINTENANCE);
  }

  @Override
  public String id() {
    return "ready";
  }

  @Override
  public boolean fieldUnchanged(TicketActionState shown, TicketMetadata current) {
    return shown.ready() == current.ready();
  }

  @Override
  public TicketDbo apply(TicketDbo ticket, String value) {
    if (!"true".equals(value) && !"false".equals(value)) {
      throw new IllegalArgumentException("Choose a valid ready state.");
    }
    return ticket.toBuilder().ready(Boolean.parseBoolean(value)).build();
  }
}
