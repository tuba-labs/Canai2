package org.tubalabs.canai.http.ticket.statistics;

import static org.tubalabs.canai.http.ticket.statistics.StatisticsRun.millis;

import java.util.ArrayList;
import java.util.List;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.history.WorkStage;
import org.tubalabs.canai.board.ticket.history.WorkflowHistory;

record WorkflowWindow(long start, int iteration, String label, boolean active, String status,
                      boolean inRunningColumn) {
  static final String MANUAL_TESTING = "Manual testing";

  static List<WorkflowWindow> from(TicketMetadata ticket, List<TicketTimeDbo> events,
      List<TicketTransitionDbo> changes, WorkflowHistory workflow) {
    final List<WorkflowWindow> windows = new ArrayList<>();
    final boolean legacy = events.isEmpty() && ticket.status() != TicketStatus.TODO;
    windows.add(new WorkflowWindow(millis(ticket.created()), 0,
        legacy ? "Workflow overhead" : "Waiting in To do", false,
        legacy ? "In progress" : "To do", false));
    // Before timing was recorded, transitions provide a coarser history.
    for (final TicketTransitionDbo change : changes) {
      if (!events.isEmpty() && change.ticketVersion() >= events.getFirst().ticketVersion()) {
        break;
      }
      final Phase phase = switch (change.status().name()) {
        case "TEST" -> Phase.MANUAL_TEST;
        case "RUNNING" -> Phase.WORKING;
        case "DONE" -> Phase.DONE;
        default -> Phase.PAUSED;
      };
      if (change.ticketVersion() > 1 || phase != Phase.PAUSED) {
        windows.add(window(new TicketTimeDbo(ticket.id(), change.id(), change.ticketVersion(),
            change.entered(), phase), workflow, false));
      }
    }
    for (final TicketTimeDbo event : events) {
      windows.add(window(event, workflow, event == events.getFirst()));
    }
    return windows;
  }

  private static WorkflowWindow window(TicketTimeDbo event, WorkflowHistory workflow,
      boolean initial) {
    final long start = millis(event.at());
    final int iteration = workflow.iteration(event);
    // Worker admission can occur in To do, and pauses can occur in Running.
    final boolean running = workflow.status(event).map(status -> status == TicketStatus.RUNNING)
        .orElse(switch (event.phase()) {
          case WORKING, QUEUED, MERGE_QUEUE, NEEDS_INPUT -> true;
          default -> false;
        });
    return switch (event.phase()) {
      case READY -> new WorkflowWindow(start, initial ? 0 : iteration,
          initial ? "Waiting in To do" : "Worker queue", true, "Ready", running);
      case QUEUED -> new WorkflowWindow(start, iteration, "Worker queue", true, "Queued", running);
      case MERGE_QUEUE -> new WorkflowWindow(start, iteration, "Merge queue", true, "Queued",
          running);
      case WORKING -> new WorkflowWindow(start, iteration,
          workflow.stage(event).orElse(WorkStage.OTHER) == WorkStage.MERGE
              ? "Merge execution" : "Workflow overhead", true, "In progress", running);
      case NEEDS_INPUT -> new WorkflowWindow(start, iteration, "Human input", false, "Needs input",
          running);
      case PAUSED -> new WorkflowWindow(start, iteration, "Paused", false, "Paused", running);
      case MANUAL_TEST -> new WorkflowWindow(start, iteration, MANUAL_TESTING, false,
          "Manual test", false);
      case DONE -> new WorkflowWindow(start, 0, "Paused", false, "Done", false);
    };
  }
}
