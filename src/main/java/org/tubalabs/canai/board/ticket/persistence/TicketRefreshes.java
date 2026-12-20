package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo.Outcome;

@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class TicketRefreshes {
  private final ChildRecords<TicketRefreshDbo> records;

  public List<TicketRefreshDbo> history(TicketId id) {
    return records.requireAll(id).stream()
        .sorted(Comparator.comparingLong(TicketRefreshDbo::ticketVersion)
            .thenComparing(TicketRefreshDbo::started)).toList();
  }

  public TicketRefreshDbo reserve(TicketMetadata ticket, boolean automatic, String requirements,
      String testing) {
    return records.create(ticket.id(), () -> {
      for (final TicketRefreshDbo prior : history(ticket.id())) {
        if (prior.outcome() == Outcome.STARTED || automatic && prior.automatic()
            && prior.requirements().equals(requirements)) {
          throw new TicketOptimisticLockingException("Review the previous refresh first.");
        }
      }
      return new TicketRefreshDbo(ticket.id(), UUID.randomUUID(), ticket.version(), automatic,
          requirements, testing, records.board().now(), Optional.empty(), Outcome.STARTED);
    });
  }

  public void fail(TicketRefreshDbo attempt, Outcome outcome) {
    if (outcome == Outcome.RESTARTED || outcome == Outcome.STARTED) {
      throw new IllegalArgumentException("Expected a failed refresh.");
    }
    records.edit(attempt.ticketId(), attempt.id(), current -> {
      requirePending(attempt);
      return finish(current, outcome);
    });
  }

  void requirePending(TicketRefreshDbo attempt) {
    if (attempt.outcome() != Outcome.STARTED
        || records.find(attempt.ticketId(), attempt.id()).filter(attempt::equals).isEmpty()) {
      throw new TicketOptimisticLockingException("The checkout refresh changed.");
    }
  }

  void stageRestart(TicketWrite write, TicketRefreshDbo attempt) throws IOException {
    records.stage(write, finish(attempt, Outcome.RESTARTED), Optional.of(attempt));
  }

  private TicketRefreshDbo finish(TicketRefreshDbo attempt, Outcome outcome) {
    return attempt.toBuilder().finished(Optional.of(records.board().now())).outcome(outcome)
        .build();
  }
}
