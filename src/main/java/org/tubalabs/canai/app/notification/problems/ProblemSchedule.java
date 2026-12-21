package org.tubalabs.canai.app.notification.problems;

import java.io.IOException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.delivery.NotificationProblems;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.ProblemSubscriptionChanged;
import org.tubalabs.canai.app.restart.CoalescingTask;
import org.tubalabs.canai.app.restart.RestartAdmission;

/** Integrity checks run separately from provider dispatch and never overlap. */
@Component
@ConditionalOnProperty(name = "canai.engine.enabled", matchIfMissing = true)
final class ProblemSchedule {
  private final BoardBaseService boards;
  private final BoardProblemAlerts alerts;
  private final ProblemWatchRepository watches;
  private final NotificationProblems problems;
  private final CoalescingTask scan;

  ProblemSchedule(RestartAdmission admission, BoardBaseService boards, BoardProblemAlerts alerts,
      ProblemWatchRepository watches, NotificationProblems problems) {
    this.boards = boards;
    this.alerts = alerts;
    this.watches = watches;
    this.problems = problems;
    scan = new CoalescingTask(admission::reconciliation, Thread::startVirtualThread, this::check);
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
    poll();
  }

  @Scheduled(fixedDelay = 60000)
  void poll() {
    scan.request();
  }

  private void check() {
    try {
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
    }
  }
}
