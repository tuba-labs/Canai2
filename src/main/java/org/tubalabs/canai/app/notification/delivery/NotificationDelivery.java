package org.tubalabs.canai.app.notification.delivery;

import java.io.IOException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.notification.delivery.DeliveryDbo.State;
import org.tubalabs.canai.app.notification.settings.Destination;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.Target;
import org.tubalabs.canai.integration.notification.ArticleAvailability;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;

@Component
@RequiredArgsConstructor
final class NotificationDelivery {
  private final NotificationSettings settings;
  private final DeliveryRepository deliveries;
  private final ArticleAvailability pages;
  private final DeliveryAttempt attempts;

  void advance(DeliveryDbo row, long now) throws IOException {
    if (row.due() > now && row.state() != State.UNAVAILABLE) {
      return;
    }
    final Optional<Target> current = settings.target(row.board(), row.destination());
    if (current.isEmpty() || !current.get().route().equals(row.route())
        || !accepts(current.get().destination(), row.message())) {
      // Never transfer queued messages or remote parent IDs to a different recipient.
      deliveries.save(row.toBuilder().state(State.CANCELLED).build());
      return;
    }
    final Target target = current.orElseThrow();
    if (row.due() > now && row.configuration().equals(target.revision())) {
      return;
    }
    final DeliveryDbo active = row.toBuilder().configuration(target.revision()).build();
    if (target.provider().isEmpty()) {
      attempts.defer(active, row.uncertain() ? State.UNKNOWN : State.UNAVAILABLE, now);
    } else if (!row.uncertain() && row.message().article().isPresent()
        && !pages.available(row.message().article().orElseThrow(), row.revision())) {
      attempts.defer(active, State.PAGES, now);
    } else {
      attempts.run(active, target, now);
    }
  }

  private static boolean accepts(Destination destination, Notification message) {
    return message.event() == Event.TEST
        || destination.enabled() && destination.events().includes(message);
  }
}
