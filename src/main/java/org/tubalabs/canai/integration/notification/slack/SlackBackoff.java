package org.tubalabs.canai.integration.notification.slack;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.integration.notification.NotificationProvider.Result;

/** Other channels using the same bot must also respect Slack's Retry-After window. */
@RequiredArgsConstructor
final class SlackBackoff {
  private final Clock clock;
  private final Map<UUID, Long> pausedUntil = new HashMap<>();

  Result submit(String token, Supplier<Result> send) {
    final UUID bot = UUID.nameUUIDFromBytes(token.getBytes(StandardCharsets.UTF_8));
    final int remaining = remaining(bot);
    if (remaining > 0) {
      return Result.retryAfter(remaining);
    }
    final Result result = send.get();
    if (result.retryAfterSeconds() > 0) {
      pause(bot, result.retryAfterSeconds());
    }
    return result;
  }

  private synchronized int remaining(UUID bot) {
    final long now = clock.millis();
    pausedUntil.values().removeIf(deadline -> deadline <= now);
    return (int) Math.ceilDiv(pausedUntil.getOrDefault(bot, now) - now, 1000);
  }

  private synchronized void pause(UUID bot, int seconds) {
    pausedUntil.merge(bot, clock.millis() + seconds * 1000L, Math::max);
  }
}
