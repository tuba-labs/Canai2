package org.tubalabs.canai.http;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.subtask.SubtaskWorkflow.Decision;

/** The specific failure shown at confirmation, including activity outside the core version. */
record RetrySelection(TicketId id, long version, Kind kind, UUID attempt, Instant activity) {
  enum Kind {
    INVALID_REPLY, EXECUTION_ERROR, SUBTASK, CLEANUP
  }

  static Optional<RetrySelection> current(TicketGitRepoStorage store, TicketMetadata ticket) {
    if (ticket.status() != TicketStatus.RUNNING || ticket.ready()
        || ticket.releaseCandidate().isPresent()) {
      return Optional.empty();
    }
    final TicketId id = ticket.id();
    if (ticket.ticketSubState().filter(TicketStatus.RUNNING.substate().CANCELING::equals)
        .isPresent()) {
      return store.cancellations().current(id).filter(TicketCancellationDbo::failed)
          .flatMap(TicketCancellationDbo::exchange)
          .flatMap(attempt -> selection(store, ticket, Kind.CLEANUP, attempt));
    }
    return store.blocker(id).flatMap(item -> switch (item.kind()) {
      case INVALID_REPLY -> selection(store, ticket, Kind.INVALID_REPLY, item.reference());
      case EXECUTION_ERROR -> selection(store, ticket,
          ticket.type() == TicketType.SEQUENTIAL && store.subtasks().progress(id)
              .failure().filter(item.reference()::equals).isPresent()
              ? Kind.SUBTASK : Kind.EXECUTION_ERROR, item.reference());
      case AI_TESTS, INTERVIEW -> Optional.empty();
    });
  }

  private static Optional<RetrySelection> selection(TicketGitRepoStorage store,
      TicketMetadata ticket, Kind kind, UUID attempt) {
    if (store.retry(ticket.id(), attempt).isPresent()) {
      return Optional.empty();
    }
    return Optional.of(new RetrySelection(ticket.id(), ticket.version(), kind, attempt,
        store.lastActivity(ticket.id()).toInstant()));
  }

  boolean batchEligible(TicketGitRepoStorage store, TicketMetadata ticket) {
    return kind != Kind.CLEANUP && (ticket.type() != TicketType.SEQUENTIAL
        || store.subtasks().progress(id).failure().isEmpty());
  }

  public String label() {
    return kind == Kind.CLEANUP ? "Retry cleanup" : "Retry";
  }

  void queue(TicketGitRepoStorage store, String confirmation) {
    switch (kind) {
      case INVALID_REPLY -> store.retryInvalidReply(id, version, attempt, confirmation);
      case EXECUTION_ERROR -> store.retryExecution(id, version, attempt, confirmation);
      case SUBTASK -> store.recoveries().retry(id, attempt, confirmation, () -> {
        store.decideSubtask(id, version, attempt, Decision.RETRY, 0);
        return null;
      });
      case CLEANUP -> store.cancellations().retry(id, version, attempt, confirmation);
    }
  }

  public String value() {
    return id + ":" + version + ":" + kind + ":" + attempt + ":" + activity;
  }

  static List<RetrySelection> parse(List<String> selected) {
    final Map<TicketId, RetrySelection> checks = new LinkedHashMap<>();
    try {
      for (final String value : selected) {
        final String[] parts = value.split(":", 5);
        if (parts.length != 5) {
          throw new IllegalArgumentException("Incomplete selection.");
        }
        final TicketId id = new TicketId(parts[0]);
        final RetrySelection check = new RetrySelection(id, Long.parseLong(parts[1]),
            Kind.valueOf(parts[2]), TicketFields.uuid(parts[3]), Instant.parse(parts[4]));
        final RetrySelection previous = checks.putIfAbsent(id, check);
        if (check.version() < 1 || previous != null && !previous.equals(check)) {
          throw new IllegalArgumentException("Expected one failure per ticket.");
        }
      }
    } catch (final IllegalArgumentException | DateTimeParseException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid retry selection", e);
    }
    return List.copyOf(checks.values());
  }
}
