package org.tubalabs.canai.integration.notification.discord;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.NotificationProvider;

@Component
final class DiscordProvider implements NotificationProvider {
  private final ObjectMapper json;
  private final HttpClient client;
  private final Clock clock;
  private final Map<UUID, DiscordBot> bots = new ConcurrentHashMap<>();
  private final ConcurrentMap<String, Long> sharedChannels = new ConcurrentHashMap<>();

  @Autowired
  DiscordProvider(ObjectMapper json) {
    this(json, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
        .followRedirects(HttpClient.Redirect.NEVER).build(), Clock.systemUTC());
  }

  DiscordProvider(ObjectMapper json, HttpClient client, Clock clock) {
    this.json = json;
    this.client = client;
    this.clock = clock;
  }

  @Override
  public String id() {
    return "Discord";
  }

  @Override
  public boolean replies() {
    return true;
  }

  @Override
  public Optional<String> validationError(Access access) {
    return issue(access).map(InvalidSetting::getMessage);
  }

  @Override
  public void validate(Access access) {
    final Optional<InvalidSetting> problem = issue(access);
    if (problem.isPresent()) {
      throw problem.get();
    }
  }

  private static Optional<InvalidSetting> issue(Access access) {
    if (!DiscordResponse.snowflake(access.address())) {
      return Optional.of(new InvalidSetting("address",
          "Enter a numeric Discord channel ID. Use Copy Channel ID in Discord."));
    }
    if (!access.credential().matches("[A-Za-z0-9._-]{1,512}")) {
      return Optional.of(new InvalidSetting("credential",
          "Enter the Discord bot token without spaces or the Bot prefix."));
    }
    return Optional.empty();
  }

  @Override
  public Result send(Access access, UUID key, Notification message, Optional<String> parent) {
    final Optional<String> error = validationError(access);
    if (error.isPresent()) {
      return Result.unavailable(error.orElseThrow());
    }
    final String channel = access.address();
    final URI url = URI.create("https://discord.com/api/v10/channels/" + channel + "/messages");
    final HttpRequest request = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(15))
        .header("Authorization", "Bot " + access.credential())
        .header("User-Agent", "DiscordBot (https://github.com/tubalabs/canai, 1.0)")
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(
            DiscordMessage.render(key, message, parent).toString())).build();
    // Share rate limits across destinations without retaining their credentials.
    final UUID bot = UUID.nameUUIDFromBytes(access.credential().getBytes(StandardCharsets.UTF_8));
    final DiscordBot sender = bots.computeIfAbsent(bot, ignored ->
        new DiscordBot(json, client, clock, new DiscordRateLimits(sharedChannels)));
    return sender.post(request, channel, parent.isPresent());
  }
}
