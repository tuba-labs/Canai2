package org.tubalabs.canai.app.notification.problems;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.delivery.NotificationProblems;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.ProblemSubscriptionChanged;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;

/** Integrity checks run separately from provider dispatch and never overlap. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "canai.engine.enabled", matchIfMissing = true)
final class ProblemSchedule {
  private final RestartAdmission admission;
  private final BoardBaseService boards;
  private final BoardProblemAlerts alerts;
  private final ProblemWatchRepository watches;
  private final NotificationProblems problems;
  private final AtomicBoolean running = new AtomicBoolean();
  private final AtomicBoolean changed = new AtomicBoolean();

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
    changed.set(true);
    poll();
  }

  @Scheduled(fixedDelay = 60000)
  void poll() {
    admission.background().ifPresent(this::start);
  }

  private void start(Permit permit) {
    if (!running.compareAndSet(false, true)) {
      permit.close();
      return;
    }
    try {
      Thread.startVirtualThread(() -> {
        try (permit) {
          changed.set(false);
          for (final BoardBaseDbo board : boards.list()) {
            try {
              alerts.scan(board);
              problems.monitor(board.id(), false);
            } catch (final IOException | RuntimeException failure) {
              problems.monitor(board.id(), true);
            }
          }
          problems.monitor("", false);
        } catch (final IOException | RuntimeException failure) {
          problems.monitor("", true);
        } finally {
          running.set(false);
          if (changed.get()) {
            poll();
          }
        }
      });
    } catch (final RuntimeException | Error failure) {
      running.set(false);
      permit.close();
      throw failure;
    }
  }
}
