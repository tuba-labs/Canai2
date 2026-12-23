package org.tubalabs.canai.app.metrics;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.ai.HarnessActivity;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Occupancy;

@Service
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class MetricsService {
  static final int INTERVAL_SECONDS = 5;
  private static final Duration RETENTION = Duration.ofHours(6);
  private static final long LIMIT = RETENTION.toSeconds() / INTERVAL_SECONDS;

  private final MachineProbe machine;
  private final HarnessActivity activity;
  private final ResourceLeaseManager leases;
  private final Clock clock;
  private final long startedAt;
  private final NavigableMap<Long, MetricSample> history = new TreeMap<>();
  private final RecentClients clients = new RecentClients();

  @Autowired
  MetricsService(MachineProbe machine, HarnessActivity activity, ResourceLeaseManager leases,
      ApplicationContext context) {
    this(machine, activity, leases, Clock.systemUTC(), context.getStartupDate());
  }

  MetricSample sample() {
    final MachineUsage usage = machine.read();
    final Occupancy occupancy = leases.occupancy();
    final long now = clock.millis();
    final MetricSample sample = new MetricSample(now, usage, activity.lastMinute(now),
        activity.running(), occupancy);
    append(sample);
    return sample;
  }

  public synchronized void recordRequest(String ip) {
    final long now = clock.millis();
    clients.record(ip, now, now - RETENTION.toMillis());
  }

  private synchronized void append(MetricSample sample) {
    expire(clock.millis());
    history.put(sample.timestamp(), sample);
    if (history.size() > LIMIT) {
      history.pollFirstEntry();
    }
  }

  /** Send only new samples while the caller's last timestamp still belongs to this history. */
  public synchronized Snapshot snapshot(long after) {
    final long now = clock.millis();
    expire(now);
    final NavigableMap<Long, MetricSample> updates = history.containsKey(after)
        ? history.tailMap(after, false) : history;
    final long uptimeSeconds = Math.max(0, now - startedAt) / 1000;
    return new Snapshot(now, uptimeSeconds, history.size(), List.copyOf(updates.values()),
        clients.snapshot());
  }

  private void expire(long now) {
    final long cutoff = now - RETENTION.toMillis();
    clients.expire(cutoff, now);
    history.headMap(cutoff, true).clear();
    history.tailMap(now, false).clear();
  }

  public record Snapshot(
      long now, long uptimeSeconds, int size, List<MetricSample> samples,
      List<ClientActivity> clients) {
  }
}
