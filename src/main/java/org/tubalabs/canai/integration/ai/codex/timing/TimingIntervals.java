package org.tubalabs.canai.integration.ai.codex.timing;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalLong;
import org.tubalabs.canai.integration.ai.RunTiming;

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
      changes.add(new Boundary(Math.max(0, start), activity, 1));
      changes.add(new Boundary(end, activity, -1));
    }
  }

  RunTiming measure(long elapsed, OptionalLong inference) {
    return measure(elapsed, inference, false);
  }

  RunTiming measure(long elapsed, OptionalLong inference, boolean trackResources) {
    changes.sort(Comparator.comparingLong(Boundary::time));
    final int[] active = new int[Activity.values().length];
    final long[] totals = new long[active.length];
    long previous = 0;
    boolean sampled = false;
    for (final Boundary boundary : changes) {
      final long time = Math.min(boundary.time(), elapsed);
      // Attribute simultaneous work to tests, other commands, resource waits, then sampling.
      for (int i = 0; i < active.length; i++) {
        if (active[i] > 0) {
          totals[i] += time - previous;
          break;
        }
      }
      if (time == elapsed) {
        break;
      }
      active[boundary.activity().ordinal()] += boundary.delta();
      sampled |= boundary.activity() == Activity.MODEL;
      previous = time;
    }
    return new RunTiming(elapsed, totals[Activity.TEST.ordinal()],
        totals[Activity.COMMAND.ordinal()],
        sampled ? OptionalLong.of(totals[Activity.MODEL.ordinal()]) : OptionalLong.empty(),
        inference, trackResources ? OptionalLong.of(totals[Activity.RESOURCE.ordinal()])
            : OptionalLong.empty());
  }

  private record Boundary(long time, Activity activity, int delta) {
  }
}
