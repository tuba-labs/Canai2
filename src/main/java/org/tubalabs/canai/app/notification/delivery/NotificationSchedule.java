package org.tubalabs.canai.app.notification.delivery;

import java.io.IOException;
import java.time.Clock;
import java.util.concurrent.Executor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.DeliveryReady;
import org.tubalabs.canai.app.notification.NotificationEvents;
import org.tubalabs.canai.app.restart.AdmissionOpened;
import org.tubalabs.canai.app.restart.CoalescingTask;
import org.tubalabs.canai.app.restart.RestartAdmission;

@Component
@ConditionalOnProperty(name = "canai.engine.enabled", matchIfMissing = true)
final class NotificationSchedule {
  private final CoalescingTask recovery;
  private final CoalescingTask dispatch;

  @Autowired
  NotificationSchedule(RestartAdmission admission, BoardBaseService boards,
      NotificationEvents events, DeliveryRepository deliveries, NotificationDelivery delivery,
      NotificationProblems problems) {
    this(admission, boards, events, deliveries, delivery, problems, Clock.systemUTC(),
        Thread::startVirtualThread);
  }

  NotificationSchedule(RestartAdmission admission, BoardBaseService boards,
      NotificationEvents events, DeliveryRepository deliveries, NotificationDelivery delivery,
      NotificationProblems problems, Clock clock, Executor executor) {
    final NotificationDispatch workers = new NotificationDispatch(admission, deliveries,
        delivery, problems, executor, this::ready, clock::millis);
    dispatch = new CoalescingTask(admission::reconciliation, executor, () -> {
      try {
        workers.dispatch();
      } catch (final IOException | RuntimeException failure) {
        problems.storage("", true);
      }
    });
    recovery = new CoalescingTask(admission::reconciliation, executor, () -> {
      try {
        boards.list().forEach(events::replay);
        problems.storage("/replay", false);
      } catch (final IOException | RuntimeException failure) {
        problems.storage("/replay", true);
      } finally {
        ready();
      }
    });
  }

  @Scheduled(fixedDelay = 5000)
  @EventListener(AdmissionOpened.class)
  void poll() {
    recovery.request();
  }

  @EventListener(DeliveryReady.class)
  void ready() {
    dispatch.request();
  }
}
