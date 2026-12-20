package org.tubalabs.canai.integration.ai.codex.timing;

import java.util.ArrayList;
import java.util.List;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval.Source;
import org.tubalabs.canai.integration.ai.activity.AgentActivity;
import org.tubalabs.canai.integration.ai.codex.timing.TimingIntervals.Activity;

/** Commands and sampling can split a reported interval without changing the activity. */
final class ActivityTimeline {
  private final List<ActivityInterval> intervals = new ArrayList<>();
  private AgentActivity reported;

  void report(AgentActivity activity) {
    reported = activity;
  }

  void add(long start, long end, Activity measured) {
    if (start >= end || measured == Activity.RESOURCE) {
      return;
    }
    if (measured == Activity.TEST) {
      append(start, end, AgentActivity.RUNNING_TESTS, Source.MEASURED);
    } else if (reported == null) {
      append(start, end, AgentActivity.OTHER, Source.UNREPORTED);
    } else {
      append(start, end, reported, Source.REPORTED);
    }
  }

  private void append(long start, long end, AgentActivity activity, Source source) {
    if (!intervals.isEmpty()) {
      final ActivityInterval last = intervals.getLast();
      if (last.endMs() == start && last.activity() == activity && last.source() == source) {
        intervals.set(intervals.size() - 1, last.toBuilder().endMs(end).build());
        return;
      }
    }
    intervals.add(new ActivityInterval(start, end, activity, source));
  }

  List<ActivityInterval> intervals() {
    return List.copyOf(intervals);
  }
}
