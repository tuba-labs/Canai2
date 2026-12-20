package org.tubalabs.canai.http.ticket;

import static org.tubalabs.canai.http.ticket.TimingBreakdown.duration;
import static org.tubalabs.canai.http.ticket.TimingBreakdown.share;

import java.time.OffsetDateTime;
import java.util.List;
import org.tubalabs.canai.board.ticket.history.TicketElapsed;
import org.tubalabs.canai.board.ticket.history.TicketElapsed.Period;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.history.WorkflowHistory;

record TicketTimeView(TimingBreakdown total, List<Entry> log, String asOf, boolean partial,
                      WorkflowSummary workflow) {
  static TicketTimeView from(TicketElapsed time, OffsetDateTime now, WorkflowHistory workflow) {
    final long elapsed = time.totalMs();
    final TimingBreakdown total = new TimingBreakdown(duration(elapsed), List.of(
        share("Worker queue", time.workerMs(), elapsed),
        share("Merge queue", time.mergeMs(), elapsed),
        share("Resource wait", time.resourceMs(), elapsed),
        share("Agent work", time.agentMs(), elapsed),
        share("Workflow and other", time.workflowMs(), elapsed)), null);
    final List<Period> periods = time.periods();
    return new TicketTimeView(total, periods.stream().map(p -> Entry.from(p, workflow)).toList(),
        periods.getLast().active() ? TicketTimeline.format(now) : null,
        periods.getFirst().event().phase() != Phase.READY, WorkflowSummary.from(time, workflow));
  }

  record Entry(String time, String label, String counted, String resourceWait) {
    static Entry from(Period period, WorkflowHistory workflow) {
      final String label = switch (period.event().phase()) {
        case READY -> "Ready in To do";
        case QUEUED -> "Worker queue";
        case MERGE_QUEUE -> "Merge queue";
        case WORKING -> workflow.stage(period.event()).map(ActivityView::label)
            .orElse("Processing");
        case NEEDS_INPUT -> "Needs input";
        case PAUSED -> "Paused";
        case MANUAL_TEST -> "Manual test";
        case DONE -> "Done";
      };
      final String spent = switch (period.event().phase()) {
        case MANUAL_TEST, DONE -> "";
        default -> duration(period.elapsedMs());
      };
      return new Entry(TicketTimeline.format(period.event().at()), label, spent,
          period.resourceMs() > 0 ? duration(period.resourceMs()) : null);
    }
  }
}
