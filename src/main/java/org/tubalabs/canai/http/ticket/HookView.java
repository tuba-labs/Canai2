package org.tubalabs.canai.http.ticket;

import static org.tubalabs.canai.http.ticket.TimingBreakdown.duration;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.tubalabs.canai.board.ticket.history.ManualHookDbo;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.history.WorkflowHistory;

record HookView(int iteration, String delay, String execution, String outcome) {
  static List<HookView> from(int iterations, List<TicketTimeDbo> events,
      WorkflowHistory workflow, List<ManualHookDbo> hooks) {
    final Map<Integer, HookView> rows = new TreeMap<>();
    for (int number = 1; number <= iterations; number++) {
      rows.put(number, new HookView(number, "—", "—", "Unavailable"));
    }
    for (final TicketTimeDbo event : events) {
      if (event.phase() == Phase.MANUAL_TEST) {
        final int iteration = workflow.iteration(event);
        hooks.stream().filter(hook -> hook.id().equals(event.id())).findFirst()
            .ifPresent(hook -> rows.put(iteration, from(iteration, event.at(), hook)));
      }
    }
    return new ArrayList<>(rows.values());
  }

  private static HookView from(int iteration, OffsetDateTime arrival, ManualHookDbo hook) {
    final String outcome = switch (hook.outcome()) {
      case STARTED -> "Started";
      case SKIPPED -> "Skipped";
      case FAILED -> "Failed";
      case SUCCEEDED -> "Succeeded";
    };
    return new HookView(iteration, between(Optional.of(arrival), hook.started()),
        between(hook.started(), hook.finished()), outcome);
  }

  private static String between(Optional<OffsetDateTime> start, Optional<OffsetDateTime> end) {
    return start.flatMap(first -> end.filter(last -> !last.isBefore(first))
        .map(last -> duration(Duration.between(first, last).toMillis()))).orElse("—");
  }
}
