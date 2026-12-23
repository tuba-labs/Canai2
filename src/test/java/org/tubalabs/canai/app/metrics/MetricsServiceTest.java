package org.tubalabs.canai.app.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.tubalabs.canai.app.ai.HarnessActivity;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Occupancy;
import org.tubalabs.canai.app.metrics.history.ResourceHistory;
import org.tubalabs.canai.integration.ai.TokenUsage;

class MetricsServiceTest {
  private final Clock clock = mock(Clock.class);
  private final MachineProbe machine = mock(MachineProbe.class);
  private final HarnessActivity activity = mock(HarnessActivity.class);
  private final ResourceLeaseManager leases = mock(ResourceLeaseManager.class);
  private long now = 10_000;
  private final MetricsService metrics = new MetricsService(machine, activity, leases, clock, now);

  @BeforeEach
  void setUp() {
    when(clock.millis()).thenAnswer(call -> now);
    when(leases.occupancy()).thenReturn(new Occupancy(2, Optional.of(3), 1));
    when(machine.read()).thenReturn(new MachineUsage(Optional.of(8), Optional.of(3.2),
        Optional.of(32.0), Optional.of(16.0)));
  }

  @Test
  void uptimeAdvancesWithoutNewSamplesAndOutlastsHistory() {
    now += 1999;
    assertThat(metrics.snapshot(-1).uptimeSeconds()).isEqualTo(1);
    metrics.sample();
    final long cursor = now;
    now += 5000;
    assertThat(metrics.snapshot(cursor).uptimeSeconds()).isEqualTo(6);
    now += Duration.ofDays(3).toMillis();
    final MetricsService.Snapshot expired = metrics.snapshot(cursor);
    assertThat(expired.samples()).isEmpty();
    assertThat(expired.uptimeSeconds()).isEqualTo(Duration.ofDays(3).toSeconds() + 6);
  }

  @Test
  void samplesWithoutPageRequestsAndReturnsOnlyNewReadingsOnRefresh() {
    final ScheduledExecutorService timer = mock(ScheduledExecutorService.class);
    final ResourceHistory history = mock(ResourceHistory.class);
    final MetricsSampler sampler = new MetricsSampler(metrics, history, timer);
    final ArgumentCaptor<Runnable> task = ArgumentCaptor.forClass(Runnable.class);
    sampler.start();
    verify(timer).scheduleAtFixedRate(task.capture(), eq(0L), eq(5L), eq(TimeUnit.SECONDS));
    final TokenUsage tokens = new TokenUsage(1000, OptionalLong.of(400), 200);
    when(activity.lastMinute(now)).thenReturn(Optional.of(tokens));
    when(activity.running()).thenReturn(3, 2);
    task.getValue().run();
    now += 5000;
    task.getValue().run();
    final MetricsService.Snapshot first = metrics.snapshot(-1);
    first.samples().forEach(sample -> verify(history).record(sample));
    assertThat(first.samples()).extracting(MetricSample::running).containsExactly(3, 2);
    assertThat(first.samples().getFirst()).isEqualTo(new MetricSample(10_000, machine.read(),
        Optional.of(tokens), 3, leases.occupancy()));
    assertThat(metrics.snapshot(10_000).samples()).containsExactly(first.samples().getLast());
    assertThat(metrics.snapshot(now).samples()).isEmpty();
    sampler.stop();
    verify(timer).shutdownNow();
  }

  @Test
  void reportsClientsOnIncrementalRefreshAndExpiresOnlyInactiveAddresses() {
    metrics.sample();
    final long cursor = now;
    metrics.recordRequest("192.0.2.1");
    now++;
    metrics.recordRequest("2001:db8::1");
    final MetricsService.Snapshot first = metrics.snapshot(cursor);
    assertThat(first.samples()).isEmpty();
    now++;
    metrics.recordRequest("192.0.2.1");
    assertThat(first.clients()).containsExactly(
        new ClientActivity("2001:db8::1", 10_001, 10_001),
        new ClientActivity("192.0.2.1", 10_000, 10_000));
    assertThat(metrics.snapshot(cursor).clients()).containsExactly(
        new ClientActivity("192.0.2.1", 10_000, 10_002),
        new ClientActivity("2001:db8::1", 10_001, 10_001));
    now = 10_001 + Duration.ofHours(6).toMillis();
    assertThat(metrics.snapshot(cursor).clients())
        .containsExactly(new ClientActivity("192.0.2.1", 10_000, 10_002));
    now++;
    metrics.recordRequest("192.0.2.1");
    assertThat(metrics.snapshot(cursor).clients())
        .containsExactly(new ClientActivity("192.0.2.1", now, now));
  }

  @Test
  void limitsClientHistoryByLeastRecentRequest() {
    for (int i = 0; i < 1024; i++) {
      metrics.recordRequest("2001:db8::" + i);
    }
    metrics.recordRequest("2001:db8::0");
    metrics.recordRequest("192.0.2.1");
    assertThat(metrics.snapshot(-1).clients()).hasSize(1024)
        .extracting(ClientActivity::ip).startsWith("192.0.2.1", "2001:db8::0")
        .doesNotContain("2001:db8::1");
  }

  @Test
  void boundsHighFrequencySamplesAndExpiresAtSixHoursEvenIfSamplingPauses() {
    for (int i = 0; i <= 4320; i++) {
      now += 4900;
      metrics.sample();
    }
    final MetricsService.Snapshot full = metrics.snapshot(-1);
    assertThat(full.size()).isEqualTo(4320);
    assertThat(full.samples().getFirst().timestamp()).isEqualTo(19_800);
    assertThat(metrics.snapshot(14_900).samples()).isEqualTo(full.samples());
    final long latest = now;
    now = 19_800 + Duration.ofHours(6).toMillis();
    assertThat(metrics.snapshot(-1).size()).isEqualTo(4319);
    now = latest + Duration.ofHours(6).toMillis();
    assertThat(metrics.snapshot(-1).samples()).isEmpty();
    metrics.sample();
    final MetricsService restarted = new MetricsService(machine, activity, leases, clock, now);
    final MetricsService.Snapshot fresh = restarted.snapshot(-1);
    assertThat(fresh.samples()).isEmpty();
    assertThat(fresh.uptimeSeconds()).isZero();
  }
}
