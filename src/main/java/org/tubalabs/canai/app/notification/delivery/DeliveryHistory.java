package org.tubalabs.canai.app.notification.delivery;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.Notification;

@Service
@RequiredArgsConstructor
public final class DeliveryHistory {
  private final DeliveryRepository deliveries;

  public List<Entry> history(String board, TicketId ticket) throws IOException {
    final List<Entry> entries = new ArrayList<>();
    for (final UUID id : deliveries.ids(board, ticket)) {
      final DeliveryDbo row = deliveries.read(id);
      if (!row.id().equals(id) || !row.board().equals(board)
          || row.ticket().filter(ticket::equals).isEmpty()) {
        throw new IOException("Delivery identity mismatch.");
      }
      entries.add(new Entry(Instant.ofEpochMilli(row.updated().orElse(row.created())),
          row.channel().orElse(row.destination().toString()), row.revision(), row.message(),
          state(row), row.leadId(), row.remoteId(),
          row.feedback().map(DeliveryFeedback::getMessage).or(row::advice)));
    }
    return List.copyOf(entries);
  }

  private static String state(DeliveryDbo row) {
    final String state = switch (row.state()) {
      case PENDING -> "Queued";
      case PAGES -> "Waiting for article";
      case SENDING -> "Sending";
      case RETRY -> "Retry scheduled";
      case UNKNOWN -> "Delivery uncertain";
      case UNAVAILABLE -> "Unavailable";
      case DELIVERED -> "Delivered";
      case CANCELLED -> "Cancelled";
    };
    return row.message().bodyReply() && row.state() != DeliveryDbo.State.DELIVERED
        ? "Announcement delivered · Body: " + state : state;
  }

  public record Entry(Instant at, String channel, int revision, Notification message,
                      String state, Optional<String> leadId, Optional<String> remoteId,
                      Optional<String> feedback) {
  }
}
