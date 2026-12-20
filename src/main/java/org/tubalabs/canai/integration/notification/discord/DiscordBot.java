package org.tubalabs.canai.integration.notification.discord;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import lombok.Locked;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.integration.notification.NotificationProvider.Result;
import org.tubalabs.canai.integration.notification.NotificationProvider.Status;

@RequiredArgsConstructor
final class DiscordBot {
  private final ObjectMapper json;
  private final HttpClient client;
  private final Clock clock;
  private final DiscordRateLimits limits;
  private boolean rejected;

  // Concurrent queue workers for this bot must observe the previous response's limits.
  @Locked
  Result post(HttpRequest request, String channel, boolean reply) {
    if (rejected) {
      return DiscordResponse.REJECTED_TOKEN;
    }
    final long due = limits.due(channel);
    if (due > clock.millis()) {
      return Result.rateLimitedUntil(due);
    }
    try {
      final HttpResponse<String> response = client.send(request,
          HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      final JsonNode body = parse(response.body());
      final DiscordResponse result = new DiscordResponse(response.statusCode(), body);
      rejected = result.rejectedToken();
      final boolean limited = result.rateLimited();
      limits.observe(channel, clock.millis(), limited, response.headers(), body);
      return limited ? Result.rateLimitedUntil(limits.due(channel))
          : result.interpret(channel, reply);
    } catch (final ConnectException | HttpConnectTimeoutException beforeSubmission) {
      return Result.failure(Status.RETRY);
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      return Result.failure(Status.UNKNOWN);
    } catch (final IOException failure) {
      // Discord enforces nonce uniqueness only briefly. Never blindly replay a lost response.
      return Result.failure(Status.UNKNOWN);
    }
  }

  private JsonNode parse(String body) {
    try {
      return json.readTree(body);
    } catch (final JsonProcessingException malformed) {
      return MissingNode.getInstance();
    }
  }
}
