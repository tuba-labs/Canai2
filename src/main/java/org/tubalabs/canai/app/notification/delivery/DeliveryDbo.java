package org.tubalabs.canai.app.notification.delivery;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.NotificationProvider.Issue;

/** SENDING is durable before remote I/O. A crash there requires reconciliation. */
@Builder(toBuilder = true)
record DeliveryDbo(UUID id, String board, UUID destination, UUID route, UUID configuration,
                   Optional<TicketId> article, int revision, Notification message,
                   long created, State state, int attempts, long due,
                   Optional<String> parent, boolean replacement, Optional<String> remoteId,
                   Optional<Issue> issue, Optional<DeliveryFeedback> feedback,
                   Optional<String> advice, Optional<String> threadRoot,
                   Optional<TicketId> alertTicket, Optional<String> channel,
                   Optional<String> leadId, Optional<Long> updated) {

  DeliveryDbo {
    alertTicket = alertTicket == null ? Optional.empty() : alertTicket;
    channel = channel == null ? Optional.empty() : channel;
    leadId = leadId == null ? Optional.empty() : leadId;
    updated = updated == null ? Optional.empty() : updated;
    threadRoot = threadRoot == null ? Optional.empty() : threadRoot;
    advice = advice == null ? Optional.empty() : advice;
    issue = issue == null ? Optional.empty() : issue;
    feedback = feedback == null ? Optional.empty() : feedback;
  }

  Optional<TicketId> ticket() {
    return article.or(() -> alertTicket);
  }

  enum State {
    PENDING, PAGES, SENDING, RETRY, UNKNOWN, UNAVAILABLE, DELIVERED, CANCELLED
  }

  boolean uncertain() {
    return state == State.UNKNOWN || state == State.SENDING;
  }

  boolean complete() {
    return state == State.DELIVERED || state == State.CANCELLED;
  }

  UUID submissionKey() {
    if (!message.bodyReply() && !replacement) {
      return id;
    }
    final String suffix = (message.bodyReply() ? "/body" : "")
        + (replacement ? "/replacement" : "");
    return UUID.nameUUIDFromBytes((id + suffix).getBytes(StandardCharsets.UTF_8));
  }

  Optional<String> rootReceipt() {
    if (state == State.DELIVERED && parent.isEmpty()) {
      return remoteId;
    }
    return threadRoot;
  }

  Conversation conversation() {
    return new Conversation(board, destination, route, article.map(TicketId::value)
        .orElseGet(id::toString));
  }

  record Conversation(String board, UUID destination, UUID route, String topic) {
  }
}
