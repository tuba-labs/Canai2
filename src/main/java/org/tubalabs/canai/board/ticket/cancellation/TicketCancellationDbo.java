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
    Optional<TicketId> withdrawal,
    Optional<TicketId> replacement) implements TicketChild {

  public TicketCancellationDbo(TicketId ticketId, UUID id, long ticketVersion, String requestedBy,
      OffsetDateTime requestedAt, Optional<TicketSubState> stoppedStep, State state,
      Optional<UUID> exchange, String explanation, Optional<TicketId> withdrawal) {
    this(ticketId, id, ticketVersion, requestedBy, requestedAt, stoppedStep, state, exchange,
        explanation, withdrawal, Optional.empty());
  }

  public TicketCancellationDbo {
    withdrawal = withdrawal == null ? Optional.empty() : withdrawal;
    replacement = replacement == null ? Optional.empty() : replacement;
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
