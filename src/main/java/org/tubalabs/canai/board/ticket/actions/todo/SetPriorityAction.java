package org.tubalabs.canai.board.ticket.actions.todo;

import java.util.Set;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.actions.StatusRestrictedAction;
import org.tubalabs.canai.board.ticket.actions.TicketActionState;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;

@Component
public class SetPriorityAction extends StatusRestrictedAction {
  public SetPriorityAction() {
    super(Set.of(TicketStatus.TODO));
  }

  @Override
  public String id() {
    return "priority";
  }

  @Override
  public boolean fieldUnchanged(TicketActionState shown, TicketMetadata current) {
    return shown.priority() == current.priority();
  }

  @Override
  public TicketDbo apply(TicketDbo ticket, String value) {
    return ticket.toBuilder().priority(TicketPriority.valueOf(value)).build();
  }
}
