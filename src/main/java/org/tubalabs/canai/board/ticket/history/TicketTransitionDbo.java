package org.tubalabs.canai.board.ticket.history;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;

public record TicketTransitionDbo(
    @NonNull TicketId ticketId,
    @NonNull UUID id,
    long ticketVersion,
    @NonNull OffsetDateTime entered,
    @NonNull TicketStatus status,
    @NonNull Optional<TicketSubState> step,
    @NonNull Optional<FailedRun> failedRun) implements TicketChild {
  public TicketTransitionDbo {
    TicketFields.state(status, step);
    if (ticketVersion < 1 || (failedRun.isPresent() && status != TicketStatus.DONE)) {
      throw new IllegalArgumentException("Invalid ticket transition.");
    }
  }

  public record FailedRun(@NonNull UUID exchange, @NonNull TicketSubState step) {
  }
}
