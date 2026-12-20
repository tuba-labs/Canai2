package org.tubalabs.canai.integration.notification.discord;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpHeaders;
import java.util.HashMap;
import java.util.Map;

final class DiscordRateLimits {
  private final Map<String, Long> channels = new HashMap<>();
  private long global;

  long due(String channel) {
    return Math.max(global, channels.getOrDefault(channel, 0L));
  }

  void observe(String channel, long now, int status, HttpHeaders headers, JsonNode body) {
    channels.values().removeIf(until -> until <= now);
    if (status != 429 && !"0".equals(headers.firstValue("X-RateLimit-Remaining").orElse(""))) {
      return;
    }
    final long relative = millis(headers.firstValue("X-RateLimit-Reset-After").orElse(""));
    final long reset = relative > 0 ? relative
        : millis(headers.firstValue("X-RateLimit-Reset").orElse("")) - now;
    final long retry = Math.max(millis(headers.firstValue("Retry-After").orElse("")),
        millis(body.path("retry_after").asText()));
    final long wait = Math.max(reset, retry);
    final long until = now + (wait > 0 ? wait : 5000);
    if (body.path("global").asBoolean()
        || headers.firstValue("X-RateLimit-Global").map(Boolean::parseBoolean).orElse(false)
        || "global".equals(headers.firstValue("X-RateLimit-Scope").orElse(""))) {
      global = until;
    } else {
      channels.put(channel, until);
    }
  }

  private static long millis(String seconds) {
    try {
      final double value = Double.parseDouble(seconds);
      return value > 0 && value <= Integer.MAX_VALUE ? (long) Math.ceil(value * 1000) : 0;
    } catch (final NumberFormatException invalid) {
      return 0;
    }
  }
}
