package org.tubalabs.canai.app.notification.delivery;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.notification.DeliveryReady;
import org.tubalabs.canai.app.notification.delivery.DeliveryDbo.State;
import org.tubalabs.canai.app.notification.settings.Destination;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.View;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;

@Service
@RequiredArgsConstructor
public final class NotificationQueue {
  private final NotificationSettings settings;
  private final DeliveryRepository deliveries;
  private final ApplicationEventPublisher events;

  /** One delivery per destination and revision even when several subscriptions match. */
  public void publish(String board, String source, Optional<TicketId> article, int revision,
      List<Notification> alternatives) throws IOException {
    for (final View view : settings.list(board)) {
      final Destination destination = view.destination();
      final Optional<Notification> message = alternatives.stream()
          .filter(destination.events()::includes).findFirst();
      if (destination.enabled() && message.isPresent()) {
        publish(board, view, source, article, revision, message.orElseThrow());
      }
    }
  }

  public void standalone(String board, View view, String source, Notification message)
      throws IOException {
    standalone(board, view, source, Optional.empty(), message);
  }

  public void standalone(String board, View view, String source, Optional<TicketId> ticket,
      Notification message) throws IOException {
    if (view.destination().enabled() && view.destination().events().includes(message)) {
      publish(board, view, source, ticket, 0, message);
    }
  }

  private void publish(String board, View view, String source, Optional<TicketId> ticket,
      int revision, Notification message) throws IOException {
    final String key = String.join("/", board, source, Integer.toString(revision),
        view.destination().id().toString());
    enqueue(board, view, UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)),
        ticket, revision, message);
  }

  public void test(String board, UUID destination, UUID revision) throws IOException {
    final View saved = settings.list(board).stream()
        .filter(view -> view.destination().id().equals(destination)
            && view.revision().equals(revision)).findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Reopen the saved destination."));
    enqueue(board, saved, UUID.randomUUID(), Optional.empty(), 0,
        new Notification(Event.TEST, "Canai test notification", "Test",
            "This destination can receive notifications.", Optional.empty(), Optional.empty()));
  }

  private void enqueue(String board, View view, UUID id, Optional<TicketId> ticket,
      int revision, Notification message) throws IOException {
    final DeliveryDbo row = DeliveryDbo.builder().id(id).board(board)
        .destination(view.destination().id()).route(view.route()).configuration(view.revision())
        .channel(Optional.of(view.destination().provider() + " · " + view.destination().name()))
        .article(revision > 0 ? ticket : Optional.empty())
        .alertTicket(revision == 0 ? ticket : Optional.empty())
        .revision(revision).message(message).created(System.currentTimeMillis())
        .state(State.PENDING).parent(Optional.empty()).remoteId(Optional.empty())
        .issue(Optional.empty()).feedback(Optional.empty()).advice(Optional.empty()).build();
    if (deliveries.enqueue(row)) {
      events.publishEvent(new DeliveryReady());
    }
  }
}
