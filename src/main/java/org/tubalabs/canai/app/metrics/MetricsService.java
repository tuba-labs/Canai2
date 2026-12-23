package org.tubalabs.canai.app.metrics;

import java.time.Clock;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.ai.HarnessActivity;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Occupancy;

@Service
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class MetricsService {
  static final int INTERVAL_SECONDS = 5;

  private final MachineProbe machine;
  private final HarnessActivity activity;
  private final ResourceLeaseManager leases;
  private final Clock clock;

  @Autowired
  MetricsService(MachineProbe machine, HarnessActivity activity, ResourceLeaseManager leases) {
    this(machine, activity, leases, Clock.systemUTC());
  }

  MetricSample sample() {
    final MachineUsage usage = machine.read();
    final Occupancy occupancy = leases.occupancy();
    return new MetricSample(clock.millis(), usage, activity.running(), occupancy);
  }
}
