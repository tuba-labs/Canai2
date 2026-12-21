package org.tubalabs.canai.app.deployment;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.AdmissionOpened;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.restart.RestartCheckpoint;
import org.tubalabs.canai.app.settings.BoardDeploymentChanged;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo;

@Component
@RequiredArgsConstructor
@Slf4j
final class BoardDeploymentSchedule implements RestartCheckpoint {
  private final BoardBaseService boards;
  private final BoardHookSettings hooks;
  private final RestartAdmission admission;
  private final BoardDeployment deployment;
  private final Clock clock;
  private final ScheduledExecutorService timer;
  private final Executor workers;
  private final Map<String, Check> checks = new HashMap<>();
  private final Map<String, Instant> busyUntil = new HashMap<>();
  private boolean open;

  @Autowired
  BoardDeploymentSchedule(BoardBaseService boards, BoardHookSettings hooks,
      RestartAdmission admission, BoardDeployment deployment) {
    this(boards, hooks, admission, deployment, Clock.systemDefaultZone(),
        Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("board-deployments").factory()),
        Thread::startVirtualThread);
  }

  @EventListener(AdmissionOpened.class)
  synchronized void open() {
    save();
    open = true;
    try {
      boards.list().forEach(this::configure);
    } catch (final IOException e) {
      log.warn("Cannot list boards for scheduled deployments", e);
    }
  }

  @EventListener
  synchronized void changed(BoardDeploymentChanged change) {
    if (open) {
      configure(change.board());
    }
  }

  private void configure(BoardBaseDbo board) {
    final Check current = checks.get(board.id());
    try {
      final DeploymentSettingsDbo settings = hooks.load(board).deployment();
      if (current != null && current.cadence().settings().equals(settings)) {
        return;
      }
      if (current != null) {
        checks.remove(board.id()).task().cancel(false);
      }
      if (settings.enabled()) {
        schedule(board, new DeploymentCadence(settings, clock.getZone(), clock.instant()));
      }
    } catch (final IOException | RuntimeException e) {
      log.warn("Cannot schedule deployments for {}", board.id(), e);
    }
  }

  private void schedule(BoardBaseDbo board, DeploymentCadence cadence) {
    final Instant now = clock.instant();
    final Instant due = cadence.next(now);
    final ScheduledFuture<?> task = timer.schedule(() -> check(board, cadence, due),
        Duration.between(now, due).toNanos(), TimeUnit.NANOSECONDS);
    checks.put(board.id(), new Check(cadence, task));
  }

  private synchronized void check(BoardBaseDbo board, DeploymentCadence cadence, Instant due) {
    final String id = board.id();
    final Check current = checks.get(id);
    if (current == null || current.cadence() != cadence) {
      return;
    }
    schedule(board, cadence);
    if (clock.instant().isBefore(due) || !due.isAfter(busyUntil.getOrDefault(id, Instant.MIN))) {
      return;
    }
    final Optional<Permit> reservation = admission.background();
    if (reservation.isEmpty()) {
      return;
    }
    final Permit permit = reservation.orElseThrow();
    busyUntil.put(id, Instant.MAX);
    try {
      workers.execute(() -> {
        try (permit) {
          try {
            deployment.run(board, cadence.settings(), clock);
          } finally {
            finished(id);
          }
        }
      });
    } catch (final RuntimeException e) {
      finished(id);
      permit.close();
      log.warn("Cannot submit deployment for {}", id, e);
    }
  }

  private synchronized void finished(String board) {
    busyUntil.put(board, clock.instant());
  }

  @Override
  public synchronized void save() {
    open = false;
    checks.values().forEach(check -> check.task().cancel(false));
    checks.clear();
    busyUntil.clear();
  }

  @PreDestroy
  void close() {
    save();
    timer.shutdownNow();
  }

  private record Check(DeploymentCadence cadence, ScheduledFuture<?> task) {
  }
}
