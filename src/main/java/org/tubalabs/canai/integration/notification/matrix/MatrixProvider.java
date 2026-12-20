package org.tubalabs.canai.integration.notification.matrix;

import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.NotificationProvider;
import org.tubalabs.canai.integration.notification.matrix.MatrixClient.Request;
import org.tubalabs.canai.integration.notification.matrix.MatrixClient.Response;

@Component
@RequiredArgsConstructor
final class MatrixProvider implements NotificationProvider {
  private final MatrixClient client;

  @Override
  public String id() {
    return MatrixAddress.PROVIDER;
  }

  @Override
  public boolean replies() {
    return true;
  }

  @Override
  public boolean idempotent() {
    return true;
  }

  @Override
  public void validate(Access access) {
    MatrixAddress.parse(access);
  }

  @Override
  public Result send(Access access, UUID key, Notification message, Optional<String> parent) {
    final MatrixAddress destination = MatrixAddress.parse(access);
    final String body = message.title() + " · " + message.status() + "\n" + message.excerpt()
        + message.article().map(url -> "\n" + url).orElse("")
        + message.screenshot().map(url -> "\nScreenshot: " + url).orElse("");
    final Response response = client.submit(new Request(destination, key, body, parent));
    if ("MISSING_PARENT".equals(response.code()) && parent.isPresent()) {
      return Result.failure(Status.MISSING_PARENT);
    }
    final DeliveryFeedback feedback = DeliveryFeedback.valueOf(response.code());
    final Status status = switch (feedback) {
      case PLAIN, ENCRYPTED -> Status.DELIVERED;
      case LIMIT, NETWORK -> Status.RETRY;
      default -> Status.UNAVAILABLE;
    };
    if (status == Status.DELIVERED) {
      if (response.event() == null || !response.event().matches("\\$\\S{1,1024}")) {
        return Result.failure(Status.UNKNOWN);
      }
      return new Result(status, Optional.of(response.event()), Optional.of(feedback), 0);
    }
    return new Result(status, Optional.empty(), Optional.of(feedback), response.retryAt());
  }
}
