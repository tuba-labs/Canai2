package org.tubalabs.canai.http.ticket;

import static org.tubalabs.canai.http.ticket.TimingBreakdown.duration;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.history.TicketElapsed;
import org.tubalabs.canai.board.ticket.history.TicketElapsed.Period;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.history.WorkStage;
import org.tubalabs.canai.board.ticket.history.WorkflowHistory;

record WorkflowSummary(String wall, String initial, String worker, String lock, String merging,
                       String resource, String input, String paused, List<Stage> stages) {
  static WorkflowSummary from(TicketElapsed time, WorkflowHistory workflow) {
    final List<Period> periods = time.periods();
    final Period first = periods.getFirst();
    final boolean ready = first.event().phase() == Phase.READY;
    final long initial = ready ? first.countedMs() : 0;
    final String wall = workflow.firstTest()
        .filter(test -> ready && !test.isBefore(first.event().at()))
        .map(test -> duration(Duration.between(first.event().at(), test).toMillis()))
        .orElse("Unavailable");
    final Map<Key, List<Period>> groups = new LinkedHashMap<>();
    long merging = 0;
    for (final Period period : periods) {
      final Optional<WorkStage> stage = workflow.stage(period.event());
      if (stage.isEmpty()) {
        continue;
      }
      final Key key = new Key(workflow.iteration(period.event()), stage.orElseThrow());
      groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(period);
      if (period.event().phase() == Phase.WORKING && key.stage() == WorkStage.MERGE) {
        merging += period.countedMs();
      }
    }
    final List<Stage> stages = groups.entrySet().stream()
        .map(entry -> Stage.from(entry.getKey(), entry.getValue())).toList();
    return new WorkflowSummary(wall, ready ? duration(initial) : "Unavailable",
        duration(time.workerMs() - initial),
        time.mergeMs() > 0 ? duration(time.mergeMs()) : null,
        merging > 0 ? duration(merging) : null,
        duration(time.resourceMs()), duration(sum(periods, Phase.NEEDS_INPUT)),
        duration(sum(periods, Phase.PAUSED)), stages);
  }

  private static long sum(List<Period> periods, Phase phase) {
    return periods.stream().filter(period -> period.event().phase() == phase)
        .mapToLong(Period::elapsedMs).sum();
  }

  private record Key(int iteration, WorkStage stage) {
  }

  record Stage(int iteration, String label, String elapsed, String work, String waiting) {
    static Stage from(Key key, List<Period> periods) {
      final long elapsed = periods.stream().mapToLong(Period::elapsedMs).sum();
      final long agent = periods.stream().mapToLong(Period::agentMs).sum();
      final long resource = periods.stream().mapToLong(Period::resourceMs).sum();
      final long processing = sum(periods, Phase.WORKING);
      final long waiting = elapsed - processing + resource;
      final String work = processing > 0 && agent == 0 && resource == 0
          ? "Unavailable" : duration(agent);
      return new Stage(key.iteration(), ActivityView.label(key.stage()), duration(elapsed),
          work, duration(waiting));
    }
  }
}
