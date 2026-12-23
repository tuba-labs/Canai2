package org.tubalabs.canai.board.ticket.cancellation;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;

@Builder(toBuilder = true)
public record TicketCancellationDbo(
    @NonNull TicketId ticketId,
    @NonNull UUID id,
    long ticketVersion,
    @NonNull String requestedBy,
    @NonNull OffsetDateTime requestedAt,
    @NonNull Optional<TicketSubState> stoppedStep,
    @NonNull State state,
    @NonNull Optional<UUID> exchange,
    @NonNull String explanation,
    Optional<TicketId> withdrawal) implements TicketChild {
  public TicketCancellationDbo {
    withdrawal = withdrawal == null ? Optional.empty() : withdrawal;
    TicketFields.user(requestedBy);
    if (ticketVersion < 1
        || state != State.CANCELED && (state == State.QUEUED) == exchange.isPresent()
        || ((state == State.CANCELED || state == State.FAILED || state == State.INVALID_REPLY)
            && explanation.isBlank())) {
      throw new IllegalArgumentException("Invalid ticket cancellation.");
    }
  }

  public boolean failed() {
    return state == State.FAILED || state == State.INVALID_REPLY;
  }

  public enum State {
    QUEUED, RUNNING, FAILED, INVALID_REPLY, CANCELED
  }
}
