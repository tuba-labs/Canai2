package org.tubalabs.canai.integration.notification.matrix;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.ReportPlacement;
import org.tubalabs.canai.integration.notification.NotificationProvider;
import org.tubalabs.canai.integration.notification.matrix.MatrixClient.Preview;
import org.tubalabs.canai.integration.notification.matrix.MatrixClient.Request;
import org.tubalabs.canai.integration.notification.matrix.MatrixClient.Response;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixRoute;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions;

@Component
@RequiredArgsConstructor
final class MatrixProvider implements NotificationProvider {
  private final MatrixClient client;
  private final MatrixSessions sessions;

  @Override
  public String id() {
    return MatrixAddress.PROVIDER;
  }

  @Override
  public boolean replies() {
    return true;
  }

  @Override
  public ReportPlacement reportPlacement(Optional<String> parent) {
    return parent.isEmpty() ? ReportPlacement.ANNOUNCEMENT : ReportPlacement.REPLY;
  }

  @Override
  public boolean idempotent() {
    return true;
  }

  @Override
  public void validate(Access access) {
    if (MatrixRoute.parse(access).isEmpty()) {
      MatrixAddress.parse(access);
    }
  }

  @Override
  public Result send(Access access, UUID key, Notification message, Optional<String> parent) {
    final ReportPlacement placement = message.reportPlacement()
        .orElseGet(() -> reportPlacement(parent));
    final String body = MatrixMessage.body(message, placement);
    final Optional<Preview> preview = MatrixMessage.preview(message, body);
    final Optional<MatrixRoute> route = MatrixRoute.parse(access);
    final Response response;
    if (route.isPresent()) {
      try {
        response = sessions.use(route.get(), (directory, address) ->
            client.submit(new Request(address, key, body, parent, Optional.of(directory),
                access.trustAllDevices(), preview)));
      } catch (final IOException failure) {
        return result(Response.failure(DeliveryFeedback.MATRIX_STORAGE), parent);
      }
    } else {
      response = client.submit(new Request(MatrixAddress.parse(access), key, body, parent,
          Optional.empty(), access.trustAllDevices(), preview));
    }
    return result(response, parent);
  }

  private static Result result(Response response, Optional<String> parent) {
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
