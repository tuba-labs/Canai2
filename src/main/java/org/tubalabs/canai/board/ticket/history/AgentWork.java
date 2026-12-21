package org.tubalabs.canai.board.ticket.history;

import java.util.EnumMap;
import java.util.Map;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval;
import org.tubalabs.canai.integration.ai.activity.AgentActivity;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;

/** Old exchanges only identify measured tests. Never infer an activity from the workflow step. */
public record AgentWork(int number, int iteration, WorkStage stage, boolean timed,
                        boolean reported, Map<AgentActivity, Long> durations) {
  public static AgentWork from(AgentAttempt attempt) {
    final Map<AgentActivity, Long> values = new EnumMap<>(AgentActivity.class);
    boolean reported = false;
    if (attempt.measurement().isPresent()) {
      final RunMeasurement measurement = attempt.measurement().orElseThrow();
      if (measurement.complete()) {
        for (final ActivityInterval interval : measurement.intervals()) {
          reported |= interval.source() == ActivityInterval.Source.REPORTED;
          values.merge(interval.activity(), interval.durationMs(), Long::sum);
        }
      } else {
        final RunTiming timing = measurement.timing();
        values.put(AgentActivity.RUNNING_TESTS, timing.testMs());
        values.put(AgentActivity.OTHER,
            timing.elapsedMs() - timing.resourceWaitMs().orElse(0) - timing.testMs());
      }
    }
    return new AgentWork(attempt.number(), attempt.iteration(), attempt.stage(),
        attempt.measurement().isPresent(), reported, Map.copyOf(values));
  }

  public long totalMs() {
    return durations.values().stream().mapToLong(Long::longValue).sum();
  }
}
