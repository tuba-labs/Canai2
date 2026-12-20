package org.tubalabs.canai.integration.notification;

import java.util.Optional;
import java.util.UUID;

/**
 * Send a new message with bounded network timeouts. Keep authentication, escaping and
 * platform limits in the adapter. Never log access, raw responses or exception details.
 */
public interface NotificationProvider {
  String id();

  /** Validate merged settings locally. Only return fixed, public instructions. */
  default Optional<String> validationError(Access access) {
    return Optional.empty();
  }

  default boolean replies() {
    return false;
  }

  /** True only when resubmitting the same key cannot create another message. */
  default boolean idempotent() {
    return false;
  }

  Result send(Access access, UUID key, Notification message, Optional<String> parent);

  /** Return RETRY only when the previous attempt is known to have had no effect. */
  default Result reconcile(Access access, UUID key) {
    return Result.failure(Status.UNKNOWN);
  }

  record Access(String address, String credential) {
    @Override
    public String toString() {
      return "[private destination]";
    }
  }

  enum Status {
    DELIVERED, MISSING_PARENT, RETRY, UNKNOWN, UNAVAILABLE
  }

  /** Advice is public, persisted text. Never include request, response or exception data. */
  record Result(Status status, Optional<String> messageId, Optional<String> advice,
                long retryAtMillis) {
    public static Result delivered(String messageId) {
      return new Result(Status.DELIVERED, Optional.ofNullable(messageId), Optional.empty(), 0);
    }

    public static Result failure(Status status) {
      return new Result(status, Optional.empty(), Optional.empty(), 0);
    }

    public static Result unavailable(String advice) {
      return new Result(Status.UNAVAILABLE, Optional.empty(), Optional.of(advice), 0);
    }

    public static Result rateLimitedUntil(long earliest) {
      return new Result(Status.RETRY, Optional.empty(),
          Optional.of("Rate limited. Canai will retry automatically."), earliest);
    }
  }
}
