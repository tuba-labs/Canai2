package org.tubalabs.canai.app.metrics.history;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Occupancy;
import org.tubalabs.canai.app.metrics.MachineUsage;
import org.tubalabs.canai.app.metrics.MetricSample;
import org.tubalabs.canai.app.metrics.history.ResourceReport.Measure;
import org.tubalabs.canai.app.metrics.history.ResourceReport.Readings;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;

class ResourceHistoryTest {
  private static final long START = Instant.parse("2024-01-01T00:00:00Z").toEpochMilli();
  private static final long DAY = 86_400_000L;
  @TempDir
  Path root;
  private final RestartAdmission admission = new RestartAdmission();
  private CanaiRuntimeDirectory runtime;
  private ResourceHistory history;

  @BeforeEach
  void start() {
    runtime = new CanaiRuntimeDirectory(root.toString(), root.toString());
    history = new ResourceHistory(runtime, admission);
  }

  @Test
  void weightsValidSamplesAcrossMinutesAndRestartsAndKeepsActivityAligned() {
    history.record(sample(START, 2.0, 8.0, 1));
    history = new ResourceHistory(runtime, admission);
    history.record(sample(START + 5000, 4.0, null, 2));
    history.record(sample(START + 60_000, 9.0, 12.0, 6));
    final ResourceReport report = history.report(START, START + 120_000, START + 120_000);
    assertThat(report.points()).hasSize(2);
    final Readings total = report.totals().orElseThrow();
    assertThat(total.cpuPercent()).isEqualTo(new Measure(3, 50, 90));
    assertThat(total.cores()).isEqualTo(new Measure(3, 5, 9));
    assertThat(total.saturated()).isOne();
    assertThat(total.gb()).isEqualTo(new Measure(2, 10, 12));
    assertThat(total.ramPercent()).isEqualTo(new Measure(2, 50, 60));
    assertThat(total.running()).isEqualTo(new Measure(3, 3, 6));
    assertThat(total.occupied()).isEqualTo(new Measure(3, 1, 1));
    assertThat(total.waiting()).isEqualTo(new Measure(3, 2, 5));
    assertThat(report.points().getLast().readings().waiting().average()).isEqualTo(5);
    assertThat(history.report(START + 1, START + 120_000, START + 120_000)
        .totals().orElseThrow().cpuPercent().average()).isEqualTo(90);
    assertThat(history.report(START, START + 60_000, START + DAY)
        .totals().orElseThrow().cpuPercent().peak()).isEqualTo(40);
  }

  @Test
  void preservesZerosAndGapsBetweenIndependentCounters() {
    history.record(sample(START, null, 0.0, 1));
    history.record(sample(START + 120_000, 0.0, null, 2));
    final ResourceReport report = history.report(START - DAY, START + 180_000, START + DAY);
    assertThat(report.totals().orElseThrow().cores()).isEqualTo(new Measure(1, 0, 0));
    assertThat(report.totals().orElseThrow().gb()).isEqualTo(new Measure(1, 0, 0));
    final ResourceReport shortRange = history.report(START - 60_000, START + 180_000, START + DAY);
    assertThat(shortRange.points()).extracting(ResourceReport.Point::start)
        .containsExactly(START, START + 120_000);
    assertThat(shortRange.points().getFirst().readings().cores().count()).isZero();
    assertThat(shortRange.points().getLast().readings().gb().count()).isZero();
  }

  @Test
  void expiresByCalendarYearAndFallsBackToHoursAfterThirtyDays() {
    history.record(sample(START, 2.0, 4.0, 1));
    history.record(sample(START + 60_000, 4.0, 8.0, 3));
    history = new ResourceHistory(runtime, admission);
    assertThat(history.report(START, START + 120_000, START + 30 * DAY).resolutionMs())
        .isEqualTo(60_000);
    final ResourceReport year = history.report(START, START + 366 * DAY, START + 366 * DAY);
    assertThat(year.resolutionMs()).isEqualTo(3_600_000);
    assertThat(year.totals().orElseThrow().cores()).isEqualTo(new Measure(2, 3, 4));
    assertThat(history.report(START, START + DAY, START + 367 * DAY).points()).isEmpty();
    assertThat(history.report(START, START + 60_000, START + 31 * DAY).points()).isEmpty();
  }

  @Test
  void storageFailureReleasesAdmissionAndRetriesOnNextReading() throws IOException {
    final Path blocked = Files.createDirectory(root.resolve("resource-minutes-v1.bin"));
    history.record(sample(START, 2.0, 8.0, 1));
    assertThat(history.report(START, START + DAY, START + DAY).unavailable()).isTrue();
    try (final RestartAdmission.Permit worker = admission.worker().orElseThrow()) {
      assertThat(admission.status().workers()).isOne();
    }
    Files.delete(blocked);
    history.record(sample(START + 5000, 4.0, 10.0, 2));
    final ResourceReport report = history.report(START, START + DAY, START + DAY);
    assertThat(report.unavailable()).isFalse();
    assertThat(report.totals().orElseThrow().cores()).isEqualTo(new Measure(1, 4, 4));
  }

  static MetricSample sample(long at, Double cpu, Double memory, int running) {
    final MachineUsage usage = new MachineUsage(Optional.of(10), Optional.ofNullable(cpu),
        Optional.of(20.0), Optional.ofNullable(memory));
    return new MetricSample(at, usage, Optional.empty(), running,
        new Occupancy(1, Optional.of(2), running - 1));
  }
}
