package org.tubalabs.canai.app.deployment;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.restart.AdmissionOpened;
import org.tubalabs.canai.app.restart.RestartCheckpoint;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.DeploymentInterval;

@Component
@RequiredArgsConstructor
@Slf4j
final class DeploymentSchedule implements RestartCheckpoint {
  private final DeploymentLauncher launcher;
  private final BoardSettingsManager settings;
  private final TestDeployment deployment;
  private final ScheduledExecutorService timer;
  private Optional<ScheduledFuture<?>> task = Optional.empty();
  private Optional<DeploymentInterval> current = Optional.empty();

  @Autowired
  DeploymentSchedule(DeploymentLauncher launcher, BoardSettingsManager settings,
      TestDeployment deployment) {
    this(launcher, settings, deployment, Executors.newSingleThreadScheduledExecutor(
        Thread.ofPlatform().daemon().name("test-deployment").factory()));
  }

  @EventListener(AdmissionOpened.class)
  synchronized void open() {
    if (launcher.board().isEmpty()) {
      return;
    }
    try {
      apply(DeploymentInterval.from(settings.loadScheduling()));
    } catch (final IOException | IllegalArgumentException e) {
      apply(new DeploymentInterval(0));
      log.warn("Cannot read automatic deployment settings", e);
    }
  }

  @EventListener
  synchronized void configure(DeploymentInterval interval) {
    if (current.isPresent()) {
      apply(interval);
    }
  }

  private void apply(DeploymentInterval interval) {
    if (current.filter(interval::equals).isPresent()) {
      return;
    }
    save();
    current = Optional.of(interval);
    final int minutes = interval.minutes();
    if (minutes > 0) {
      task = Optional.of(timer.scheduleWithFixedDelay(() -> check(interval),
          minutes, minutes, TimeUnit.MINUTES));
    }
  }

  private synchronized void check(DeploymentInterval interval) {
    // A cancelled callback can still be awaiting this monitor after disable and re-enable.
    if (current.filter(active -> active == interval).isPresent()) {
      launcher.board().ifPresent(id -> deployment.requestManaged(id, false));
    }
  }

  @Override
  public synchronized void save() {
    task.ifPresent(scheduled -> scheduled.cancel(false));
    task = Optional.empty();
    current = Optional.empty();
  }

  @PreDestroy
  void close() {
    timer.shutdownNow();
  }
}
