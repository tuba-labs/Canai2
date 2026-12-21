package org.tubalabs.canai.app.notification.delivery;

import java.io.IOException;
import org.tubalabs.canai.app.restart.RestartAdmission;

/** Run one pass at a controlled instant, leaving subsequent passes to the test. */
final class ManualDispatch {
  private final NotificationDispatch workers;
  private long now;

  ManualDispatch(DeliveryRepository deliveries, NotificationDelivery delivery,
      NotificationProblems problems) {
    workers = new NotificationDispatch(new RestartAdmission(), deliveries, delivery, problems,
        Runnable::run, () -> {}, () -> now);
  }

  void dispatch(long millis) throws IOException {
    now = millis;
    workers.dispatch();
  }
}
