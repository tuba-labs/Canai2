package org.tubalabs.canai.board.ticket.input;

import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;

/** The workflow state of one interview round. Questions are independently addressable. */
@Builder(toBuilder = true)
public record TicketInputDbo(
    @NonNull TicketId ticketId,
    @NonNull UUID id,
    long sequence,
    long ticketVersion,
    @NonNull Optional<TicketSubState> step,
    int questionCount,
    @NonNull State state) implements TicketChild {
  public TicketInputDbo {
    if (sequence < 1 || ticketVersion < 1 || questionCount < 1) {
      throw new IllegalArgumentException("Invalid interview round.");
    }
    TicketFields.state(TicketStatus.RUNNING, step);
  }

  public enum State {
    AWAITING_ANSWERS, ANSWERED, RESUMED
  }
}
