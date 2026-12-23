package org.tubalabs.canai.http.ticket.statistics;

import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.board.data.TicketRunEstimate;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.history.WorkflowHistory;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

record SelectedTest(TicketId id, int iteration) {
  static SelectedTest parse(String value) {
    final String[] parts = value.split(":", 2);
    try {
      final int iteration = parts.length == 2 ? Integer.parseInt(parts[1]) : 0;
      if (iteration < 1) {
        throw new IllegalArgumentException("Expected a positive testing iteration.");
      }
      return new SelectedTest(new TicketId(parts[0]), iteration);
    } catch (final IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid test selection", e);
    }
  }

  Snapshot read(TicketGitRepoStorage store, TicketCostEstimator estimator, long now) {
    return store.readSnapshot(id, () -> {
      final TicketMetadata ticket = store.metadata(id);
      if (ticket.status() != TicketStatus.TEST || ticket.responseVersion() != iteration) {
        throw new TicketOptimisticLockingException("Stale Ready for RC iteration for " + id);
      }
      final List<String> categories = store.categories().list(id).stream()
          .map(TicketMemoryCategoryDbo::categoryId).toList();
      final List<TicketTimeDbo> events = store.timeLog().history(id);
      final List<TicketTransitionDbo> changes = store.history().transitions(id);
      final List<WorkflowWindow> windows = WorkflowWindow.from(ticket, events, changes,
          new WorkflowHistory(iteration, changes));
      // Runs partition the windows on the detail page but do not affect their totals.
      final long active = events.isEmpty() && changes.isEmpty() ? -1
          : ElapsedLedger.measure(windows, new ArrayDeque<>(), now, false).active();
      return new Snapshot(id, ticket.title(), categories,
          estimator.estimateRuns(store.prompts().history(id)),
          Math.max(0, now - windows.getFirst().start()), active, ticket.created(),
          manualTestEntry(changes, events));
    });
  }

  static Optional<OffsetDateTime> manualTestEntry(List<TicketTransitionDbo> changes,
      List<TicketTimeDbo> events) {
    if (!changes.isEmpty() && changes.getLast().status() == TicketStatus.TEST) {
      return Optional.of(changes.getLast().entered());
    }
    if (!events.isEmpty() && events.getLast().phase() == TicketTimeDbo.Phase.MANUAL_TEST) {
      return Optional.of(events.getLast().at());
    }
    return Optional.empty();
  }

  record Snapshot(TicketId id, String title, List<String> categories, List<TicketRunEstimate> runs,
                  long elapsed, long active, OffsetDateTime created,
                  Optional<OffsetDateTime> manualTest) {
  }
}
