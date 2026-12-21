package org.tubalabs.canai.app.metrics;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.metrics.history.ResourceHistory;

/** Keep measurements independent of the ticket scheduler and board synchronization. */
@Component
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
@Slf4j
final class MetricsSampler {
  private final MetricsService metrics;
  private final ResourceHistory history;
  private final ScheduledExecutorService timer;

  @Autowired
  MetricsSampler(MetricsService metrics, ResourceHistory history) {
    this(metrics, history, Executors.newSingleThreadScheduledExecutor(
        Thread.ofPlatform().daemon().name("canai-metrics").factory()));
  }

  @PostConstruct
  void start() {
    timer.scheduleAtFixedRate(this::sample, 0, MetricsService.INTERVAL_SECONDS, TimeUnit.SECONDS);
  }

  private void sample() {
    try {
      history.record(metrics.sample());
    } catch (final RuntimeException e) {
      log.warn("Could not sample metrics", e);
    }
  }

  @PreDestroy
  void stop() {
    timer.shutdownNow();
  }
}
