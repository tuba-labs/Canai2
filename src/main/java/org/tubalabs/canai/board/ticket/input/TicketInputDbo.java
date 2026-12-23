package org.tubalabs.canai.board.ticket.input;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.Maintenance.Scope;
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
    @NonNull State state,
    Optional<OffsetDateTime> requestedAt,
    Optional<OffsetDateTime> resumedAt,
    Optional<UUID> originatingExchange,
    Optional<String> sourceRevision,
    Optional<String> targetRevision,
    Optional<Scope> maintenanceScope,
    Optional<Review> review,
    Optional<InterviewResults> results) implements TicketChild {
  public TicketInputDbo {
    if (sequence < 1 || ticketVersion < 1 || questionCount < 1) {
      throw new IllegalArgumentException("Invalid interview round.");
    }
    TicketFields.state(TicketStatus.RUNNING, step);
    requestedAt = Objects.requireNonNullElse(requestedAt, Optional.empty());
    resumedAt = Objects.requireNonNullElse(resumedAt, Optional.empty());
    originatingExchange = Objects.requireNonNullElse(originatingExchange, Optional.empty());
    sourceRevision = Objects.requireNonNullElse(sourceRevision, Optional.empty());
    results = Objects.requireNonNullElse(results, Optional.empty());
    review = Objects.requireNonNullElse(review, Optional.empty());
    if (review.isPresent() && (questionCount != 1 || originatingExchange.isEmpty()
        || step.filter(TicketStatus.RUNNING.substate().YOLO_PLAN::equals).isEmpty())) {
      throw new IllegalArgumentException("Invalid YOLO plan review.");
    }
    maintenanceScope = Objects.requireNonNullElse(maintenanceScope, Optional.empty());
    targetRevision = Objects.requireNonNullElse(targetRevision, Optional.empty());
  }

  public TicketInputDbo(TicketId ticketId, UUID id, long sequence, long ticketVersion,
      Optional<TicketSubState> step, int questionCount, State state) {
    this(ticketId, id, sequence, ticketVersion, step, questionCount, state,
        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
        Optional.empty(), Optional.empty(), Optional.empty());
  }

  public boolean yoloReview() {
    return review.isPresent();
  }

  public enum Review {
    YOLO
  }

  public boolean maintenanceReview() {
    return maintenanceScope.isPresent();
  }

  /** Bind the round to its attempt even when successive replies ask identical questions. */
  public static UUID roundId(TicketId ticket, long sequence, UUID exchange) {
    return UUID.nameUUIDFromBytes(("interview:" + ticket + ":" + sequence + ":" + exchange)
        .getBytes(StandardCharsets.UTF_8));
  }

  public boolean readyToResume() {
    return state == State.ANSWERED;
  }

  public enum State {
    AWAITING_ANSWERS, ANSWERED, RESUMED
  }
}
