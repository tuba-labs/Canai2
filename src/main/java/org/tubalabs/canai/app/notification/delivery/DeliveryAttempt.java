package org.tubalabs.canai.app.notification.delivery;

import java.io.IOException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.notification.delivery.DeliveryDbo.State;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.Target;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.ReportPlacement;
import org.tubalabs.canai.integration.notification.NotificationProvider;
import org.tubalabs.canai.integration.notification.NotificationProvider.Result;
import org.tubalabs.canai.integration.notification.NotificationProvider.Status;

@Component
@RequiredArgsConstructor
final class DeliveryAttempt {
  private final DeliveryRepository deliveries;
  private final BoardHookSettings hooks;

  void run(DeliveryDbo row, Target target, long now) throws IOException {
    final NotificationProvider provider = target.provider().orElseThrow();
    final boolean bound = row.uncertain() || row.replacement() || row.message().bodyReply();
    final Optional<String> parent = bound ? row.parent()
        : provider.replies() ? deliveries.parent(row.conversation()) : Optional.empty();
    final DeliveryDbo sending = row.toBuilder().state(State.SENDING).parent(parent)
        .message(prepare(row, provider, parent))
        .issue(Optional.empty()).feedback(Optional.empty()).advice(Optional.empty()).build();
    deliveries.save(sending);
    final Result result = submit(sending, target, row.uncertain());
    if (result.status() == Status.MISSING_PARENT && parent.isPresent()) {
      final DeliveryDbo standalone = sending.toBuilder().parent(Optional.empty())
          .message(announcement(row.message(), provider.reportPlacement(Optional.empty())))
          .replacement(true).build();
      deliveries.save(standalone);
      finish(standalone, submit(standalone, target, false), provider, now);
    } else {
      finish(sending, result, provider, now);
    }
  }

  private static Notification prepare(DeliveryDbo row, NotificationProvider provider,
      Optional<String> parent) {
    final Notification message = row.message();
    if (message.reportPlacement().isPresent()) {
      return message;
    }
    // Retries from before placement was recorded may recover a receipt for a short announcement.
    final boolean fresh = row.state() == State.PENDING || row.state() == State.PAGES;
    return announcement(message, fresh ? provider.reportPlacement(parent) : ReportPlacement.REPLY);
  }

  private static Notification announcement(Notification message, ReportPlacement placement) {
    if (message.post().isEmpty() || message.bodyReply()) {
      return message;
    }
    return message.toBuilder().reportPlacement(Optional.of(placement)).build();
  }

  private Result submit(DeliveryDbo row, Target target, boolean uncertain) {
    final NotificationProvider provider = target.provider().orElseThrow();
    try {
      if (uncertain) {
        final Result found = provider.reconcile(target.access(), row.submissionKey());
        if (found.status() != Status.RETRY
            && !(found.status() == Status.UNKNOWN && provider.idempotent())) {
          return found.status() == Status.UNAVAILABLE ? Result.failure(Status.UNKNOWN) : found;
        }
      }
      final Notification message = row.message();
      final boolean share = !message.bodyReply()
          && target.destination().events().includeTestUrl().contains(message.event());
      final Notification outgoing = share
          ? message.toBuilder().testUrl(hooks.testUrl(row.board())).build() : message;
      return provider.send(target.access(), row.submissionKey(), outgoing, row.parent());
    } catch (final RuntimeException failure) {
      // Transport exceptions may contain credentials. Submission may already have succeeded.
      return Result.failure(Status.UNKNOWN);
    }
  }

  private void finish(DeliveryDbo row, Result result, NotificationProvider provider, long now)
      throws IOException {
    if (result.status() == Status.DELIVERED) {
      if (row.message().post().isPresent() && !row.message().bodyReply()
          && row.message().reportPlacement().orElseThrow() == ReportPlacement.REPLY) {
        queueBody(row, result, provider, now);
        return;
      }
      deliveries.save(row.toBuilder().state(State.DELIVERED).remoteId(result.messageId())
          .feedback(result.feedback()).build());
      return;
    }
    final State state = switch (result.status()) {
      case UNKNOWN -> State.UNKNOWN;
      case RETRY -> State.RETRY;
      default -> State.UNAVAILABLE;
    };
    final long retryAt = Math.max(result.retryAt(), now + result.retryAfterSeconds() * 1000L);
    defer(row.toBuilder().issue(result.issue()).feedback(result.feedback())
        .advice(result.advice()).build(), state, now, retryAt);
  }

  private void queueBody(DeliveryDbo row, Result result, NotificationProvider provider, long now)
      throws IOException {
    if (result.messageId().isEmpty()) {
      defer(row, State.UNKNOWN, now);
      return;
    }
    final String lead = result.messageId().orElseThrow();
    final String root = row.parent().orElse(lead);
    // One durable transition records the lead receipt and schedules only the remaining reply.
    deliveries.save(row.toBuilder().state(State.PENDING).attempts(0).due(now)
        .message(row.message().toBuilder().bodyReply(true).build())
        .leadId(Optional.of(lead)).threadRoot(Optional.of(root))
        .parent(Optional.of(provider.bodyParent(root, lead)))
        .replacement(false).build());
  }

  void defer(DeliveryDbo row, State state, long now) throws IOException {
    defer(row.toBuilder().issue(Optional.empty()).feedback(Optional.empty())
        .advice(Optional.empty()).build(), state, now, 0);
  }

  private void defer(DeliveryDbo row, State state, long now, long retryAt) throws IOException {
    final long backoff = 5L << Math.min(8, row.attempts());
    final long delay = state == State.UNAVAILABLE ? 900 : Math.min(900, backoff);
    deliveries.save(row.toBuilder().state(state).attempts(row.attempts() + 1)
        .due(Math.max(now + delay * 1000, retryAt)).build());
  }
}
