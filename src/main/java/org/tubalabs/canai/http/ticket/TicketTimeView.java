package org.tubalabs.canai.http.ticket;

import static org.tubalabs.canai.http.ticket.TimingBreakdown.duration;
import static org.tubalabs.canai.http.ticket.TimingBreakdown.share;

import java.time.OffsetDateTime;
import java.util.List;
import org.tubalabs.canai.board.ticket.history.TicketElapsed;
import org.tubalabs.canai.board.ticket.history.TicketElapsed.Period;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;

record TicketTimeView(TimingBreakdown total, List<Entry> log, String asOf, boolean partial) {
  static TicketTimeView from(TicketElapsed time, OffsetDateTime now) {
    final long elapsed = time.totalMs();
    final TimingBreakdown total = new TimingBreakdown(duration(elapsed), List.of(
        share("Worker queue", time.workerMs(), elapsed),
        share("Merge queue", time.mergeMs(), elapsed),
        share("Resource wait", time.resourceMs(), elapsed),
        share("Agent work", time.agentMs(), elapsed),
        share("Workflow and other", time.workflowMs(), elapsed)), null);
    final List<Period> periods = time.periods();
    return new TicketTimeView(total, periods.stream().map(Entry::from).toList(),
        periods.getLast().active() ? TicketTimeline.format(now) : null,
        periods.getFirst().event().phase() != Phase.READY);
  }

  record Entry(String time, String label, String counted, String resourceWait) {
    static Entry from(Period period) {
      final String label = switch (period.event().phase()) {
        case READY -> "Ready · Worker queue";
        case QUEUED -> "Worker queue";
        case MERGE_QUEUE -> "Merge queue";
        case WORKING -> "Processing";
        case NEEDS_INPUT -> "Needs input";
        case PAUSED -> "Paused";
        case MANUAL_TEST -> "Manual test";
        case DONE -> "Done";
      };
      return new Entry(TicketTimeline.format(period.event().at()), label,
          period.active() ? duration(period.countedMs()) : "",
          period.resourceMs() > 0 ? duration(period.resourceMs()) : null);
    }
  }
}
