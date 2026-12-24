package org.tubalabs.canai.integration.notification.slack;

import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.NotificationProvider;

@Component
final class SlackProvider implements NotificationProvider {
  private final RestClient client;
  private final SlackBackoff backoff = new SlackBackoff(Clock.systemUTC());

  @Autowired
  SlackProvider(RestClient.Builder builder) {
    this(builder.requestFactory(requestFactory()).build());
  }

  SlackProvider(RestClient client) {
    this.client = client;
  }

  private static JdkClientHttpRequestFactory requestFactory() {
    final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(Duration.ofSeconds(5)).build();
    final JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
    factory.setReadTimeout(Duration.ofSeconds(15));
    return factory;
  }

  @Override
  public String id() {
    return "Slack";
  }

  @Override
  public boolean replies() {
    return true;
  }

  @Override
  public String bodyParent(String root, String announcement) {
    return root;
  }

  @Override
  public void validate(Access access) {
    if (!access.address().matches("[CG][A-Z0-9]+")) {
      throw new InvalidSetting("address", "Enter the Slack channel ID from channel details.");
    }
    if (!access.credential().matches("(?:xoxe\\.)?xoxb-[A-Za-z0-9_-]+")) {
      throw new InvalidSetting("credential", "Enter the Slack workspace’s bot token.");
    }
  }

  @Override
  public Result send(Access access, UUID key, Notification message, Optional<String> parent) {
    try {
      validate(access);
    } catch (final IllegalArgumentException invalid) {
      return Result.failure(Status.UNAVAILABLE);
    }
    final Optional<String> thread = message.article().isPresent() ? parent : Optional.empty();
    final Optional<SlackReceipt> receipt = thread.flatMap(SlackReceipt::parse)
        .filter(saved -> saved.channel().equals(access.address()));
    if (thread.isPresent() && receipt.isEmpty()) {
      return Result.failure(Status.UNKNOWN);
    }
    return backoff.submit(access.credential(), () -> post(access, message, receipt));
  }

  private Result post(Access access, Notification message, Optional<SlackReceipt> receipt) {
    try {
      return client.post().uri("https://slack.com/api/chat.postMessage")
          .headers(headers -> headers.setBearerAuth(access.credential()))
          .contentType(MediaType.APPLICATION_JSON)
          .body(SlackMessage.body(access.address(), message, receipt))
          .exchange((request, response) ->
              SlackResponse.read(response, access.address(), receipt.isPresent()));
    } catch (final ResourceAccessException transport) {
      if (transport.contains(ConnectException.class)
          || transport.contains(UnknownHostException.class)
          || transport.contains(HttpConnectTimeoutException.class)) {
        return Result.failure(Status.RETRY);
      }
      return Result.failure(Status.UNKNOWN);
    } catch (final RestClientException unreadable) {
      return Result.failure(Status.UNKNOWN);
    }
  }
}
