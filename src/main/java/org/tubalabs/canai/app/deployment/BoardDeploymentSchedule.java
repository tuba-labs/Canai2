package org.tubalabs.canai.app.deployment;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
import org.tubalabs.canai.app.deployment.BoardDeployment.Result;
import org.tubalabs.canai.app.deployment.TestDeployment.Status;
import org.tubalabs.canai.app.restart.AdmissionOpened;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.restart.RestartCheckpoint;
import org.tubalabs.canai.app.settings.BoardDeploymentChanged;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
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
  private final Map<BoardBaseDbo, DeploymentSettingsDbo> commands = new HashMap<>();
  private final Map<BoardBaseDbo, Status> results = new HashMap<>();
  private final Map<BoardBaseDbo, String> shortcuts = new HashMap<>();
  private final Set<BoardBaseDbo> hiddenActions = new HashSet<>();
  private final Map<BoardBaseDbo, DeploymentTrigger> pendingMerges = new HashMap<>();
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
      final BoardHookSettingsDbo configured = hooks.load(board);
      shortcuts.remove(board);
      if (configured.showOpenTest()) {
        configured.validTestUrl().ifPresent(url -> shortcuts.put(board, url.toASCIIString()));
      }
      if (configured.hideDeployNow()) {
        hiddenActions.add(board);
      } else {
        hiddenActions.remove(board);
      }
      final DeploymentSettingsDbo settings = configured.deployment();
      if (!settings.onMerge()) {
        pendingMerges.remove(board);
      }
      if (settings.command().isEmpty()) {
        commands.remove(board);
        results.remove(board);
      } else if (!settings.equals(commands.put(board, settings))) {
        results.remove(board);
      }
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
    submit(board, cadence.settings(), DeploymentTrigger.CRON);
  }

  synchronized void merged(BoardBaseDbo board, DeploymentTrigger trigger) {
    final DeploymentSettingsDbo plan = commands.get(board);
    if (!open || plan == null || !plan.onMerge()) {
      return;
    }
    if (busy(board.id())) {
      // One follow-up fetch covers all merges that arrived during the pinned build.
      pendingMerges.put(board, trigger);
    } else {
      submit(board, plan, trigger);
    }
  }

  synchronized Optional<String> openTestUrl(BoardBaseDbo board) {
    return Optional.ofNullable(shortcuts.get(board));
  }

  synchronized boolean showDeployNow(BoardBaseDbo board) {
    return !hiddenActions.contains(board);
  }

  synchronized Optional<Status> display(BoardBaseDbo board, Optional<String> branch) {
    final Status latest = results.getOrDefault(board, new Status(true, ""));
    if (busy(board.id())) {
      return Optional.of(Status.inProgress("Deployment in progress.")
          .withManualCompletion(latest.manualCompletion()));
    }
    if (!commands.containsKey(board)) {
      return Optional.empty();
    }
    if (branch.isEmpty()) {
      return Optional.of(new Status(false, "Set a testing branch in General."));
    }
    return Optional.of(latest);
  }

  synchronized Status deploy(BoardBaseDbo board) {
    final DeploymentSettingsDbo plan = commands.get(board);
    if (!open || plan == null) {
      return new Status(false, "Set a deployment command in Stage hooks.");
    }
    if (busy(board.id())) {
      return Status.inProgress("Deployment already underway.");
    }
    if (!showDeployNow(board)) {
      return new Status(false, "Manual deployment is disabled.");
    }
    return submit(board, plan, DeploymentTrigger.MANUAL);
  }

  synchronized boolean busy(String id) {
    return Instant.MAX.equals(busyUntil.get(id));
  }

  private Status submit(BoardBaseDbo board, DeploymentSettingsDbo plan,
      DeploymentTrigger trigger) {
    final String id = board.id();
    final Optional<Permit> reservation = admission.background();
    if (reservation.isEmpty()) {
      return new Status(true, "Deployment unavailable during restart.");
    }
    final Permit permit = reservation.orElseThrow();
    busyUntil.put(id, Instant.MAX);
    try {
      workers.execute(() -> {
        try (permit) {
          Optional<Result> result = Optional.empty();
          try {
            result = deployment.run(board, plan, clock, trigger);
          } finally {
            finished(board, plan, trigger, result);
          }
        }
      });
      return Status.inProgress("Deployment in progress.");
    } catch (final RuntimeException e) {
      finished(board, plan, trigger, Optional.empty());
      permit.close();
      log.warn("Cannot submit deployment for {}", id, e);
      return new Status(true, "Could not start deployment.");
    }
  }

  private synchronized void finished(BoardBaseDbo board, DeploymentSettingsDbo plan,
      DeploymentTrigger trigger, Optional<Result> result) {
    busyUntil.put(board.id(), clock.instant());
    final DeploymentTrigger pending = pendingMerges.remove(board);
    if (plan.equals(commands.get(board)) && result.isPresent()) {
      final Result outcome = result.orElseThrow();
      final Status previous = results.getOrDefault(board, new Status(true, ""));
      results.put(board, previous.finished(outcome.message(),
          trigger.manual() && outcome.successful()));
    }
    if (pending != null) {
      merged(board, pending);
    }
  }

  @Override
  public synchronized void save() {
    open = false;
    checks.values().forEach(check -> check.task().cancel(false));
    checks.clear();
    busyUntil.clear();
    commands.clear();
    pendingMerges.clear();
    results.clear();
    hiddenActions.clear();
    shortcuts.clear();
  }

  @PreDestroy
  void close() {
    save();
    timer.shutdownNow();
  }

  private record Check(DeploymentCadence cadence, ScheduledFuture<?> task) {
  }
}
