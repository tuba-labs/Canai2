package org.tubalabs.canai.http.ticket;

import static org.tubalabs.canai.http.ticket.TimingBreakdown.duration;
import static org.tubalabs.canai.http.ticket.TimingBreakdown.share;

import java.util.ArrayList;
import java.util.List;
import org.tubalabs.canai.board.ticket.history.AgentAttempt;
import org.tubalabs.canai.board.ticket.history.AgentWork;
import org.tubalabs.canai.board.ticket.history.WorkStage;
import org.tubalabs.canai.integration.ai.activity.AgentActivity;

record ActivityView(Table total, List<Table> stages, int missing, int unreported) {
  static ActivityView from(List<AgentAttempt> attempts) {
    final List<AgentWork> runs = attempts.stream().map(AgentWork::from).toList();
    final List<Table> stages = new ArrayList<>();
    for (final WorkStage stage : WorkStage.values()) {
      final List<AgentWork> group = runs.stream().filter(run -> run.stage() == stage).toList();
      if (!group.isEmpty()) {
        stages.add(table(label(stage), group));
      }
    }
    final int timed = (int) runs.stream().filter(AgentWork::timed).count();
    final int reported = (int) runs.stream().filter(AgentWork::reported).count();
    return new ActivityView(table("All stages", runs), List.copyOf(stages), runs.size() - timed,
        timed - reported);
  }

  static String label(WorkStage stage) {
    return switch (stage) {
      case DESIGN -> "Design";
      case IMPLEMENTATION -> "Implementation";
      case MERGE -> "Merge";
      case OTHER -> "Other stages";
    };
  }

  private static Table table(String label, List<AgentWork> runs) {
    final long total = runs.stream().mapToLong(AgentWork::totalMs).sum();
    final List<Row> rows = new ArrayList<>();
    for (final AgentActivity activity : AgentActivity.values()) {
      final List<Contribution> contributions = new ArrayList<>();
      long sum = 0;
      for (final AgentWork run : runs) {
        final long value = run.durations().getOrDefault(activity, 0L);
        if (value > 0) {
          contributions.add(new Contribution("Iteration " + run.iteration() + " · "
              + label(run.stage()) + " · Run " + run.number(), duration(value)));
          sum += value;
        }
      }
      if (sum > 0) {
        rows.add(new Row(share(activity.label(), sum, total), List.copyOf(contributions)));
      }
    }
    final boolean timed = runs.stream().anyMatch(AgentWork::timed);
    return new Table(label, timed ? duration(total) : "Unavailable", List.copyOf(rows));
  }

  record Table(String label, String time, List<Row> rows) {
  }

  record Row(TimingBreakdown.Share share, List<Contribution> runs) {
  }

  record Contribution(String label, String time) {
  }
}
