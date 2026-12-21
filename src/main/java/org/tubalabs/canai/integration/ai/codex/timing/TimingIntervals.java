package org.tubalabs.canai.integration.ai.codex.timing;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalLong;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.activity.AgentActivity;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;

/** Sweep interval boundaries once, even when Codex sends overlapping or repeated spans. */
final class TimingIntervals {
  enum Activity {
    TEST, COMMAND, RESOURCE, MODEL
  }

  private final List<Boundary> changes = new ArrayList<>();

  TimingIntervals() {
  }

  TimingIntervals(TimingIntervals source) {
    changes.addAll(source.changes);
  }

  void add(Activity activity, long start, long end) {
    if (end > start && end > 0) {
      changes.add(new Boundary(Math.max(0, start), activity, 1, null));
      changes.add(new Boundary(end, activity, -1, null));
    }
  }

  void report(long time, AgentActivity activity) {
    changes.add(new Boundary(time, null, 0, activity));
  }

  RunTiming measure(long elapsed, OptionalLong inference) {
    return measure(elapsed, inference, false);
  }

  RunTiming measure(long elapsed, OptionalLong inference, boolean trackResources) {
    return partition(elapsed, inference, trackResources).timing();
  }

  RunMeasurement partition(long elapsed, OptionalLong inference, boolean trackResources) {
    final ActivityTimeline timeline = new ActivityTimeline();
    changes.sort(Comparator.comparingLong(Boundary::time));
    final int[] active = new int[Activity.values().length];
    final long[] totals = new long[active.length];
    long previous = 0;
    boolean sampled = false;
    for (final Boundary boundary : changes) {
      final long time = Math.min(boundary.time(), elapsed);
      // Attribute simultaneous work to tests, other commands, resource waits, then sampling.
      Activity winner = null;
      for (final Activity activity : Activity.values()) {
        if (active[activity.ordinal()] > 0) {
          winner = activity;
          totals[activity.ordinal()] += time - previous;
          break;
        }
      }
      timeline.add(previous, time, winner);
      previous = time;
      if (time == elapsed) {
        break;
      }
      if (boundary.report() != null) {
        timeline.report(boundary.report());
      } else {
        active[boundary.activity().ordinal()] += boundary.delta();
        sampled |= boundary.activity() == Activity.MODEL;
      }
    }
    timeline.add(previous, elapsed, null);
    final RunTiming timing = new RunTiming(elapsed, totals[Activity.TEST.ordinal()],
        totals[Activity.COMMAND.ordinal()],
        sampled ? OptionalLong.of(totals[Activity.MODEL.ordinal()]) : OptionalLong.empty(),
        inference, trackResources ? OptionalLong.of(totals[Activity.RESOURCE.ordinal()])
            : OptionalLong.empty());
    return new RunMeasurement(timing, timeline.intervals());
  }

  private record Boundary(long time, Activity activity, int delta, AgentActivity report) {
  }
}
