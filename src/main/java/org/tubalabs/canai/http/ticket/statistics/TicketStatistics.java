package org.tubalabs.canai.http.ticket.statistics;

import static org.tubalabs.canai.http.ticket.TimingBreakdown.duration;
import static org.tubalabs.canai.http.ticket.statistics.StatisticsRun.millis;

import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.board.data.TicketRunEstimate;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.history.AgentAttempt;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.history.WorkflowHistory;
import org.tubalabs.canai.http.ticket.statistics.StatisticsHierarchy.Row;

public record TicketStatistics(List<Row> rows, Row total, long active, String status,
                               boolean live, boolean ticking, String hint) {
  public String activeTime() {
    return active < 0 ? "N/A" : duration(active);
  }

  public record History(TicketDbo ticket, List<TicketTimeDbo> events,
                        List<TicketTransitionDbo> changes, WorkflowHistory workflow,
                        List<AgentAttempt> attempts, Optional<UUID> running, OffsetDateTime now) {
    public TicketStatistics summarize(List<TicketRunEstimate> estimates) {
      final List<WorkflowWindow> windows = WorkflowWindow.from(ticket, events, changes, workflow);
      final boolean live = ticket.status() != TicketStatus.DONE;
      final long end = live ? millis(now) : ticket.completed().map(StatisticsRun::millis)
          .orElse(windows.getLast().start());
      final ElapsedLedger ledger = new ElapsedLedger(runs(estimates), windows.getFirst().start());
      for (int i = 0; i < windows.size(); i++) {
        final boolean last = i == windows.size() - 1;
        ledger.accept(windows.get(i), last ? end : Math.min(end, windows.get(i + 1).start()),
            last, last && live);
      }
      final List<Row> rows = ledger.rows();
      final WorkflowWindow current = windows.getLast();
      final boolean untracked = events.isEmpty() && changes.isEmpty()
          && ticket.status() != TicketStatus.TODO;
      return new TicketStatistics(rows.subList(0, rows.size() - 1), rows.getLast(),
          untracked ? -1 : ledger.active(), status(current), live, live && current.active(),
          hint());
    }

    private String status(WorkflowWindow current) {
      if (ticket.status() == TicketStatus.DONE) {
        return "Done";
      }
      if (ticket.status() == TicketStatus.TEST) {
        return "Manual test";
      }
      return current.status();
    }

    private String hint() {
      final String first = events.stream().findFirst()
          .filter(event -> event.phase() == TicketTimeDbo.Phase.READY)
          .flatMap(event -> workflow.firstTest().map(test -> millis(test) - millis(event.at())))
          .filter(ms -> ms >= 0).map(ms -> " Ready to first Manual test " + duration(ms) + ".")
          .orElse(events.isEmpty() ? " Detailed timing may be incomplete." : "");
      return "Creation through completion or now. Each interval counts once." + first;
    }

    private Deque<StatisticsRun> runs(List<TicketRunEstimate> estimates) {
      final Map<UUID, AgentAttempt> byId = new HashMap<>();
      attempts.forEach(attempt -> byId.put(attempt.request().id(), attempt));
      final Deque<StatisticsRun> runs = new ArrayDeque<>();
      for (final TicketRunEstimate estimate : estimates.stream()
          .sorted(Comparator.comparing(run -> run.exchange().request().timestamp().toInstant()))
          .toList()) {
        final UUID id = estimate.exchange().request().id();
        runs.add(StatisticsRun.of(estimate, runs.size() + 1, workflow,
            Optional.ofNullable(byId.get(id)), running.filter(id::equals).isPresent()));
      }
      return runs;
    }
  }
}
