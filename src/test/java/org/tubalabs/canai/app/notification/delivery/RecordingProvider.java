package org.tubalabs.canai.app.notification.delivery;

import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.NotificationProvider;

final class RecordingProvider implements NotificationProvider {
  final List<Call> sent = new CopyOnWriteArrayList<>();
  final List<UUID> checked = new CopyOnWriteArrayList<>();
  final Queue<Result> results = new ConcurrentLinkedQueue<>();
  final Queue<Result> reconciliations = new ConcurrentLinkedQueue<>();
  boolean scripted;
  Result outcome = Result.failure(Status.UNKNOWN);
  boolean idempotent;

  @Override
  public String id() {
    return "fixture";
  }

  @Override
  public boolean replies() {
    return true;
  }

  @Override
  public boolean idempotent() {
    return idempotent;
  }

  @Override
  public Result send(Access access, UUID key, Notification message, Optional<String> parent) {
    sent.add(new Call(key, message, parent));
    if (scripted) {
      return expected(results, "send");
    }
    if (access.credential().equals("lost-ack")) {
      throw new IllegalStateException("secret transport details");
    }
    if (access.credential().equals("expired")) {
      return Result.failure(Status.UNAVAILABLE);
    }
    if (access.address().equals("unreliable")) {
      return Result.failure(Status.RETRY);
    }
    final Result reply = results.poll();
    return reply == null ? Result.delivered("sent-" + sent.size()) : reply;
  }

  @Override
  public Result reconcile(Access access, UUID key) {
    checked.add(key);
    return scripted ? expected(reconciliations, "reconcile") : outcome;
  }

  private static Result expected(Queue<Result> replies, String operation) {
    final Result result = replies.poll();
    if (result == null) {
      throw new AssertionError("Unexpected notification " + operation);
    }
    return result;
  }

  record Call(UUID key, Notification message, Optional<String> parent) {
  }
}
