package org.tubalabs.canai.app.notification.problems;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.delivery.NotificationProblems;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.ProblemSubscriptionChanged;
import org.tubalabs.canai.app.restart.CoalescingTask;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.settings.BoardSettingsManager;

/** Dispatch one integrity pass per board, sharing results with the minute alert checks. */
@Component
@Slf4j
@RequiredArgsConstructor
@ConditionalOnProperty(name = "canai.engine.enabled", matchIfMissing = true)
final class ProblemSchedule {
  private final BoardBaseService boards;
  private final BoardProblemAlerts alerts;
  private final ProblemWatchRepository watches;
  private final NotificationProblems problems;
  private final RestartAdmission admission;
  private final BoardSettingsManager settings;
  private final BoardProblemCache cache;
  private final Clock clock;
  private final Executor executor;
  private final Map<BoardBaseDbo, Monitor> monitors = new ConcurrentHashMap<>();

  @Autowired
  ProblemSchedule(RestartAdmission admission, BoardBaseService boards, BoardProblemAlerts alerts,
      ProblemWatchRepository watches, NotificationProblems problems, BoardSettingsManager settings,
      BoardProblemCache cache) {
    this(boards, alerts, watches, problems, admission, settings, cache, Clock.systemUTC(),
        Thread::startVirtualThread);
  }

  @EventListener(OwnershipAcquired.class)
  void reset() {
    monitors.clear();
  }

  @EventListener
  void subscriptions(ProblemSubscriptionChanged event) {
    if (event.removedOverride().isPresent()) {
      try {
        watches.reset(event.board(), event.removedOverride().orElseThrow());
      } catch (final IOException failure) {
        problems.monitor(event.board(), true);
        return;
      }
    }
    monitors.forEach((board, monitor) -> {
      if (event.board().isEmpty() || board.id().equals(event.board())) {
        monitor.changed.set(true);
        monitor.task.request();
      }
    });
  }

  @Scheduled(fixedDelay = 1000, scheduler = "displayScheduler")
  void poll() {
    final Optional<Permit> dispatch = admission.reconciliation();
    if (dispatch.isEmpty()) {
      return;
    }
    try (final Permit permit = dispatch.orElseThrow()) {
      for (final BoardBaseDbo board : boards.list()) {
        final Monitor monitor = monitors.computeIfAbsent(board, Monitor::new);
        if (monitor.alertDue() || monitor.cacheDue()) {
          monitor.task.request();
        }
      }
      problems.monitor("", false);
    } catch (final IOException | RuntimeException failure) {
      problems.monitor("", true);
    }
  }

  private final class Monitor {
    private final BoardBaseDbo board;
    private final CoalescingTask task;
    private final AtomicBoolean changed = new AtomicBoolean();
    private volatile Instant nextAlert = Instant.MIN;

    Monitor(BoardBaseDbo board) {
      this.board = board;
      task = new CoalescingTask(admission::reconciliation, executor, this::check);
    }

    boolean alertDue() {
      return changed.get() || !clock.instant().isBefore(nextAlert);
    }

    boolean cacheDue() {
      return cache.due(board, settings.cacheLifetimes(board).problems());
    }

    void check() {
      if (alertDue()) {
        changed.set(false);
        try {
          alerts.scan(board);
          problems.monitor(board.id(), false);
        } catch (final IOException | RuntimeException failure) {
          problems.monitor(board.id(), true);
        } finally {
          nextAlert = clock.instant().plusSeconds(60);
        }
      }
      // Subscribers already refreshed the cache. A missing or unreadable subscription
      // must never prevent background discovery.
      if (cacheDue()) {
        try {
          cache.refresh(board);
        } catch (final RuntimeException failure) {
          log.warn("Could not refresh board Problems for {}", board.id(), failure);
        }
      }
    }
  }
}
