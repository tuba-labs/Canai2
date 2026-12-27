package org.tubalabs.canai.integration.notification;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.integration.notification.Notification.ReportPlacement;

/**
 * Send a new message with bounded network timeouts. Keep authentication, escaping and
 * platform limits in the adapter. Never log access, raw responses or exception details.
 */
public interface NotificationProvider {
  String id();

  /** Validate merged settings locally. Only safe instructions may appear in validation errors. */
  default void validate(Access access) {
    final Optional<String> error = validationError(access);
    if (error.isPresent()) {
      throw new IllegalArgumentException(error.orElseThrow());
    }
  }

  default Optional<String> validationError(Access access) {
    return Optional.empty();
  }

  default boolean replies() {
    return false;
  }

  /** Choose where to put the report before submitting the blog announcement. */
  default ReportPlacement reportPlacement(Optional<String> parent) {
    return ReportPlacement.REPLY;
  }

  /** Thread-only destinations can require the original conversation receipt. */
  default String bodyParent(String root, String announcement) {
    return announcement;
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

  @Builder(toBuilder = true)
  record Access(String address, String credential,
                @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean trustAllDevices) {
    public Access(String address, String credential) {
      this(address, credential, false);
    }

    @Override
    public String toString() {
      return "[private destination]";
    }
  }

  enum Status {
    DELIVERED, MISSING_PARENT, RETRY, UNKNOWN, UNAVAILABLE
  }

  enum Issue {
    CREDENTIAL, PERMISSION, CHANNEL
  }

  /** Advice is public, persisted text. Never include request, response or exception data. */
  record Result(Status status, Optional<String> messageId, Optional<DeliveryFeedback> feedback,
                long retryAt, Optional<Issue> issue, int retryAfterSeconds,
                Optional<String> advice) {
    public Result(Status status, Optional<String> messageId, Optional<DeliveryFeedback> feedback,
        long retryAt) {
      this(status, messageId, feedback, retryAt, Optional.empty(), 0, Optional.empty());
    }

    public Result(Status status, Optional<String> messageId) {
      this(status, messageId, Optional.empty(), 0);
    }

    public static Result delivered(String messageId) {
      return new Result(Status.DELIVERED, Optional.ofNullable(messageId));
    }

    public static Result failure(Status status) {
      return new Result(status, Optional.empty());
    }

    public static Result unavailable(String advice) {
      return new Result(Status.UNAVAILABLE, Optional.empty(), Optional.empty(), 0,
          Optional.empty(), 0, Optional.of(advice));
    }

    public static Result rateLimitedUntil(long earliest) {
      return new Result(Status.RETRY, Optional.empty(), Optional.empty(), earliest,
          Optional.empty(), 0, Optional.of("Rate limited. Canai will retry automatically."));
    }

    public static Result unavailable(Issue issue) {
      return new Result(Status.UNAVAILABLE, Optional.empty(), Optional.empty(), 0,
          Optional.of(issue), 0, Optional.empty());
    }

    public static Result retryAfter(int seconds) {
      return new Result(Status.RETRY, Optional.empty(), Optional.empty(), 0,
          Optional.empty(), seconds, Optional.empty());
    }
  }
}
