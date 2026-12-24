package org.tubalabs.canai.integration.notification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.BooleanNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.board.InvalidSetting;

/** Authenticate without posting or reading any channels. Never surface a provider response. */
@Component
public final class BotVerification {
  private final ObjectMapper json;
  private final HttpClient http;

  @Autowired
  BotVerification(ObjectMapper json) {
    this(json, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
        .followRedirects(HttpClient.Redirect.NEVER).build());
  }

  BotVerification(ObjectMapper json, HttpClient http) {
    this.json = json;
    this.http = http;
  }

  public String identity(String provider, String token) {
    final HttpRequest.Builder request = HttpRequest.newBuilder().timeout(Duration.ofSeconds(15));
    switch (provider) {
      case "Discord" -> {
        if (!token.matches("[A-Za-z0-9._-]{1,512}") || token.startsWith("xoxb-")
            || token.startsWith("xoxe.")) {
          throw new InvalidSetting("botToken", "Paste the Discord bot token without a Bot prefix.");
        }
        request.uri(URI.create("https://discord.com/api/v10/users/@me"))
            .header("User-Agent", "DiscordBot (https://github.com/tubalabs/canai, 1.0)")
            .header("Authorization", "Bot " + token);
      }
      case "Slack" -> {
        if (!token.matches("(?:xoxe\\.)?xoxb-[A-Za-z0-9_-]+")) {
          throw new InvalidSetting("botToken", "Paste the Slack Bot User OAuth Token.");
        }
        request.uri(URI.create("https://slack.com/api/auth.test"))
            .header("Authorization", "Bearer " + token).POST(HttpRequest.BodyPublishers.noBody());
      }
      default -> throw new InvalidSetting("provider", "Choose Discord or Slack.");
    }
    final JsonNode body = check(request.build());
    if (provider.equals("Discord")) {
      final String id = body.path("id").asText("");
      if (body.path("bot").equals(BooleanNode.TRUE) && id.matches("[0-9]+")) {
        return id;
      }
    } else if (body.path("ok").equals(BooleanNode.TRUE)) {
      final String team = body.path("team_id").asText("");
      final String bot = body.path("bot_id").asText("");
      if (team.matches("T[A-Z0-9]+") && bot.matches("B[A-Z0-9]+")) {
        return team + "/" + bot;
      }
    }
    throw new InvalidSetting("botToken", "Check the bot token and app installation.");
  }

  private JsonNode check(HttpRequest request) {
    try {
      final HttpResponse<String> response = http.send(request,
          HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() == 200) {
        return json.readTree(response.body());
      }
      if (response.statusCode() == 401 || response.statusCode() == 403) {
        throw new InvalidSetting("botToken", "Access denied. Check the bot token.");
      }
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (final IOException e) {
      // Transport and parsing errors can include private data.
    }
    throw new IllegalArgumentException("Could not verify the bot. Check connectivity and retry.");
  }
}
