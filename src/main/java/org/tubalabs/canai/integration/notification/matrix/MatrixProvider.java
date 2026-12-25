package org.tubalabs.canai.integration.notification.matrix;

import java.io.IOException;
import java.net.URI;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.notification.BlogPost;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.Notification;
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
    final String body = body(message)
        + message.testUrl().map(url -> "\nOpen test: " + url.toASCIIString()).orElse("");
    final Optional<Preview> preview = message.post()
        .filter(post -> !message.bodyReply() && post.imageCount() > 0)
        .map(post -> preview(post, message.article().orElseThrow(), body));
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

  private static Preview preview(BlogPost post, URI article, String caption) {
    final StringBuilder fallback = new StringBuilder(caption);
    for (final String image : post.images()) {
      fallback.append("\nScreenshot: ").append(article.resolve(image));
    }
    return new Preview(post, fallback.toString());
  }

  private static String body(Notification message) {
    if (message.post().isEmpty()) {
      return message.title() + " · " + message.status() + "\n" + message.excerpt()
          + message.article().map(url -> "\n" + url).orElse("")
          + message.screenshot().map(url -> "\nScreenshot: " + url).orElse("");
    }
    final BlogPost post = message.post().orElseThrow();
    if (message.bodyReply()) {
      final String text = post.body();
      final String bounded = text.codePointCount(0, text.length()) <= 6000 ? text
          : text.substring(0, text.offsetByCodePoints(0, 5999)) + "…";
      return bounded + "\n\n" + message.article().orElseThrow();
    }
    final StringBuilder lead = new StringBuilder(message.excerpt()).append('\n')
        .append(message.headline());
    post.video().ifPresent(url -> lead.append("\nWatch on YouTube: ").append(url));
    return lead.toString();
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
