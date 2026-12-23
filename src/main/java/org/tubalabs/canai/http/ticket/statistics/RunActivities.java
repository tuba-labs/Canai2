package org.tubalabs.canai.http.ticket.statistics;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.tubalabs.canai.board.ticket.history.AgentWork;
import org.tubalabs.canai.http.ticket.TimingBreakdown;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval;
import org.tubalabs.canai.integration.ai.activity.AgentActivity;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;

/** Gaps in a complete measurement are resource waits. Keep the first occurrence order. */
final class RunActivities {
  private static final String WAIT = "Resource wait";
  private final Map<String, Long> parts = new LinkedHashMap<>();
  private final long limit;
  private String last = AgentActivity.OTHER.label();

  private RunActivities(long limit) {
    this.limit = limit;
  }

  static Statistic row(StatisticsRun run, long ms, boolean inRunningColumn) {
    final RunActivities activities = new RunActivities(ms);
    final StringBuilder hint = new StringBuilder(run.name()).append(" · ")
        .append(run.attempt().request().timestamp());
    if (ms > 0 && run.attempt().measurement().isEmpty()) {
      hint.append(". Wall time from request timestamps. Harness timing unavailable.");
    }
    run.attempt().measurement().ifPresent(measurement -> {
      if (measurement.complete()) {
        activities.intervals(measurement);
      } else {
        activities.fallback(measurement);
      }
      if (!AgentWork.from(run.attempt()).reported()) {
        hint.append(". Activity reports unavailable. Only measured tests are identified.");
      }
      if (ms < measurement.timing().elapsedMs()) {
        hint.append(". Overlap or time outside the ticket excluded. See full execution details.");
      }
    });
    final List<Statistic> children = activities.parts.entrySet().stream()
        .map(entry -> Statistic.leaf(entry.getKey(), "", entry.getValue(),
            run.pending() && entry.getKey().equals(activities.last), inRunningColumn)).toList();
    return new Statistic("run-" + run.attempt().request().id(), run.stage() + run.suffix(),
        hint.toString(), ms, run.pending(), inRunningColumn, List.of(run), children,
        run.attempt().measurement().map(m -> TimingBreakdown.of(m.timing())).orElse(null));
  }

  private void intervals(RunMeasurement measurement) {
    long cursor = 0;
    for (final ActivityInterval interval : measurement.intervals()) {
      add(WAIT, cursor, interval.startMs());
      add(interval.activity().label(), interval.startMs(), interval.endMs());
      cursor = interval.endMs();
    }
    add(WAIT, cursor, limit);
  }

  private void fallback(RunMeasurement measurement) {
    final long wait = measurement.timing().resourceWaitMs().orElse(0);
    final long tested = wait + measurement.timing().testMs();
    add(WAIT, 0, wait);
    add(AgentActivity.RUNNING_TESTS.label(), wait, tested);
    add(AgentActivity.OTHER.label(), tested, limit);
  }

  private void add(String label, long start, long end) {
    final long duration = Math.min(end, limit) - start;
    if (duration > 0) {
      parts.merge(label, duration, Long::sum);
      last = label;
    }
  }
}
