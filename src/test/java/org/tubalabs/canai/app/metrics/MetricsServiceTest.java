package org.tubalabs.canai.app.metrics;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.util.Optional;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.tubalabs.canai.app.ai.HarnessActivity;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Occupancy;
import org.tubalabs.canai.app.metrics.history.ResourceHistory;

class MetricsServiceTest {
  private final Clock clock = mock(Clock.class);
  private final MachineProbe machine = mock(MachineProbe.class);
  private final HarnessActivity activity = mock(HarnessActivity.class);
  private final ResourceLeaseManager leases = mock(ResourceLeaseManager.class);
  private final MetricsService metrics = new MetricsService(machine, activity, leases, clock);
  private long now = 10_000;

  @BeforeEach
  void setUp() {
    when(clock.millis()).thenAnswer(call -> now);
    when(leases.occupancy()).thenReturn(new Occupancy(2, Optional.of(3), 1));
    when(machine.read()).thenReturn(new MachineUsage(Optional.of(8), Optional.of(3.2),
        Optional.of(32.0), Optional.of(16.0)));
  }

  @Test
  void persistsScheduledSamplesWithoutPageRequests() {
    final ScheduledExecutorService timer = mock(ScheduledExecutorService.class);
    final ResourceHistory history = mock(ResourceHistory.class);
    final MetricsSampler sampler = new MetricsSampler(metrics, history, timer);
    final ArgumentCaptor<Runnable> task = ArgumentCaptor.forClass(Runnable.class);
    sampler.start();
    verify(timer).scheduleAtFixedRate(task.capture(), eq(0L), eq(5L), eq(TimeUnit.SECONDS));
    when(activity.running()).thenReturn(3, 2);
    task.getValue().run();
    now += 5000;
    task.getValue().run();
    final MachineUsage usage = machine.read();
    final Occupancy occupancy = leases.occupancy();
    verify(history).record(new MetricSample(10_000, usage, 3, occupancy));
    verify(history).record(new MetricSample(15_000, usage, 2, occupancy));
    sampler.stop();
    verify(timer).shutdownNow();
  }
}
