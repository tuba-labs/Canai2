package org.tubalabs.canai.integration.ai.codex.timing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval.Source;
import org.tubalabs.canai.integration.ai.activity.AgentActivity;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;
import org.tubalabs.canai.integration.ai.codex.timing.TimingIntervals.Activity;

class TimingIntervalsTest {
  @Test
  void partitionsOutOfOrderOverlapsAndDuplicateSpansAcrossTheRun() {
    final TimingIntervals intervals = new TimingIntervals();
    intervals.add(Activity.TEST, 30, 50);
    intervals.add(Activity.COMMAND, 15, 80);
    intervals.add(Activity.MODEL, -8, 60);
    intervals.add(Activity.TEST, 25, 35);
    intervals.add(Activity.MODEL, -8, 60);
    intervals.add(Activity.MODEL, 90, 120);
    intervals.add(Activity.COMMAND, 101, 120);
    intervals.add(Activity.COMMAND, 88, 84);

    final RunTiming timing = intervals.measure(100, OptionalLong.of(61));
    assertThat(timing).isEqualTo(
        new RunTiming(100, 25, 40, OptionalLong.of(25), OptionalLong.of(61)));
    assertThat(timing.otherMs()).isEqualTo(10);
  }

  @Test
  void distinguishesMissingSpansFromFullyOverlappedSpans() {
    final TimingIntervals intervals = new TimingIntervals();
    intervals.add(Activity.MODEL, -5, -1);
    intervals.add(Activity.MODEL, 10, 15);
    intervals.add(Activity.TEST, 1, 6);
    assertThat(intervals.measure(10, OptionalLong.empty()).modelMs()).isEmpty();
    intervals.add(Activity.MODEL, 1, 6);
    assertThat(intervals.measure(10, OptionalLong.empty()).modelMs()).hasValue(0);
  }

  @Test
  void resourceWaitsAreExclusiveAndClippedToTheAttempt() {
    final TimingIntervals intervals = new TimingIntervals();
    intervals.add(Activity.MODEL, 0, 50);
    intervals.add(Activity.TEST, 30, 40);
    intervals.add(Activity.RESOURCE, 20, 50);
    intervals.add(Activity.RESOURCE, 45, 110);
    final RunTiming timing = intervals.measure(100, OptionalLong.empty(), true);
    assertThat(timing.resourceWaitMs()).hasValue(70);
    assertThat(timing.testMs()).isEqualTo(10);
    assertThat(timing.modelMs()).hasValue(20);
    assertThat(timing.otherMs()).isZero();
  }

  @Test
  void overlaysTestsOnReportsAndLeavesOnlyExclusiveWaitsOutsideAgentWork() {
    final TimingIntervals intervals = new TimingIntervals();
    intervals.add(Activity.MODEL, 0, 100);
    intervals.add(Activity.RESOURCE, 20, 60);
    intervals.add(Activity.TEST, 30, 50);
    intervals.add(Activity.TEST, 35, 55);
    intervals.add(Activity.COMMAND, 70, 80);
    intervals.report(10, AgentActivity.PLANNING);
    intervals.report(40, AgentActivity.CODING);
    final RunMeasurement result = intervals.partition(100, OptionalLong.empty(), true);
    assertThat(result.complete()).isTrue();
    assertThat(result.timing().resourceWaitMs()).hasValue(15);
    assertThat(result.intervals()).containsExactly(
        new ActivityInterval(0, 10, AgentActivity.OTHER, Source.UNREPORTED),
        new ActivityInterval(10, 20, AgentActivity.PLANNING, Source.REPORTED),
        new ActivityInterval(30, 55, AgentActivity.RUNNING_TESTS, Source.MEASURED),
        new ActivityInterval(60, 100, AgentActivity.CODING, Source.REPORTED));
  }

  @Test
  void rejectsOvercountingAndNegativeDurations() {
    assertThatThrownBy(() -> new RunTiming(10, 8, 1, OptionalLong.of(2), OptionalLong.empty()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new RunTiming(10, -1, 0, OptionalLong.empty(), OptionalLong.empty()))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
