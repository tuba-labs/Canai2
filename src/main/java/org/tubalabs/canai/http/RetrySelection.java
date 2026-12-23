package org.tubalabs.canai.http;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketBlocker.Kind;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** The specific failure shown at confirmation, including activity outside the core version. */
record RetrySelection(TicketId id, long version, TicketBlocker failure, Instant activity) {
  static Optional<RetrySelection> current(TicketGitRepoStorage store, TicketMetadata ticket) {
    final TicketId id = ticket.id();
    if (ticket.status() != TicketStatus.RUNNING || ticket.ready()
        || ticket.type() == TicketType.SEQUENTIAL && store.subtasks().progress(id)
            .failure().isPresent()
        || ticket.releaseCandidate().isPresent()
        || ticket.ticketSubState().filter(TicketStatus.RUNNING.substate().CANCELING::equals)
            .isPresent()
        || store.cancellations().current(id).isPresent()) {
      return Optional.empty();
    }
    return store.blocker(id)
        .filter(item -> item.kind() == Kind.INVALID_REPLY || item.kind() == Kind.EXECUTION_ERROR)
        .filter(item -> store.retry(id, item.reference()).isEmpty())
        .filter(item -> !store.recoveries().linked(id, item.reference()))
        .map(item -> new RetrySelection(id, ticket.version(), item,
            store.lastActivity(id).toInstant()));
  }

  String value() {
    return id + ":" + version + ":" + failure.kind() + ":" + failure.reference() + ":" + activity;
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
        final TicketBlocker failure = new TicketBlocker(Kind.valueOf(parts[2]),
            TicketFields.uuid(parts[3]));
        final RetrySelection check = new RetrySelection(id, Long.parseLong(parts[1]), failure,
            Instant.parse(parts[4]));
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
