package org.tubalabs.canai.integration.ai.activity;

import java.util.List;
import java.util.Optional;
import lombok.NonNull;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.RunTiming;

/** Technical and activity partitions taken at the same instant. */
public record RunMeasurement(@NonNull RunTiming timing, List<ActivityInterval> intervals) {
  public RunMeasurement {
    intervals = List.copyOf(intervals);
  }

  /** Missing or damaged child files must not inflate the saved parent duration. */
  public boolean complete() {
    long end = 0;
    long total = 0;
    long tests = 0;
    for (final ActivityInterval interval : intervals) {
      if (interval.startMs() < end || interval.endMs() > timing.elapsedMs()) {
        return false;
      }
      end = interval.endMs();
      total += interval.durationMs();
      if (interval.source() == ActivityInterval.Source.MEASURED) {
        tests += interval.durationMs();
      }
    }
    return tests == timing.testMs() && total == timing.elapsedMs() - timing.resourceWaitMs()
        .orElse(0);
  }

  public static Optional<RunMeasurement> read(HarnessRun run) {
    return run.measurement().or(() -> run.timing().map(time -> new RunMeasurement(time, List.of())));
  }
}
