package org.tubalabs.canai.http;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.history.TicketElapsed;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Cache completed active intervals. The board clock advances only the open interval. */
record SequentialTiming(long sinceMs, long previousMs) {
  static Optional<SequentialTiming> read(TicketGitRepoStorage store, TicketMetadata ticket) {
    if (ticket.type() != TicketType.SEQUENTIAL || ticket.ticketSubState()
        .filter(TicketStatus.RUNNING.substate().IMPLEMENTING::equals).isEmpty()) {
      return Optional.empty();
    }
    final List<TicketTransitionDbo> changes = store.history().transitions(ticket.id());
    if (changes.isEmpty() || !changes.getLast().step().equals(ticket.ticketSubState())) {
      return Optional.empty();
    }
    final long entered = changes.getLast().ticketVersion();
    final List<TicketTimeDbo> events = store.timeLog().history(ticket.id()).stream()
        .filter(event -> event.ticketVersion() >= entered).toList();
    if (events.isEmpty() || events.getFirst().ticketVersion() != entered) {
      return Optional.empty();
    }
    final TicketTimeDbo current = events.getLast();
    return TicketElapsed.measure(events, current.at(), List.of())
        .filter(elapsed -> elapsed.periods().getLast().active())
        .map(elapsed -> new SequentialTiming(current.at().toInstant().toEpochMilli(),
            elapsed.totalMs()));
  }
}
