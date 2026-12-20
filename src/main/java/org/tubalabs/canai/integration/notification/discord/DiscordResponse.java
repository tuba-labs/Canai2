package org.tubalabs.canai.integration.notification.discord;

import com.fasterxml.jackson.databind.JsonNode;
import org.tubalabs.canai.integration.notification.NotificationProvider.Result;
import org.tubalabs.canai.integration.notification.NotificationProvider.Status;

final class DiscordResponse {
  private DiscordResponse() {
  }

  static Result interpret(int status, JsonNode body, String channel, boolean reply) {
    if (status >= 200 && status < 300) {
      final String id = body.path("id").asText("");
      return snowflake(id) && channel.equals(body.path("channel_id").asText(channel))
          ? Result.delivered(id) : Result.failure(Status.UNKNOWN);
    }
    if (status >= 500 || status == 408) {
      return Result.failure(Status.RETRY);
    }
    final JsonNode error = body.path("code");
    final int code = error.isInt() ? error.intValue() : 0;
    if (status == 401 || code == 50014 || code == 10012) {
      return Result.unavailable("Discord rejected the credential. Replace the bot token.");
    }
    if (status == 403 || code == 50001 || code == 50013) {
      return Result.unavailable("Check the Discord bot’s channel permissions. Allow View Channel, "
          + "Send Messages, Embed Links and Read Message History.");
    }
    if (reply && (status == 400 || status == 404) && missingMessage(code, body)) {
      return Result.failure(Status.MISSING_PARENT);
    }
    if (status == 404 || code == 10003) {
      return Result.unavailable("Discord channel missing. Check the channel ID or choose another.");
    }
    return Result.unavailable("Discord rejected the message. Check the channel type and settings.");
  }

  private static boolean missingMessage(int code, JsonNode body) {
    if (code == 50035) {
      for (final JsonNode error : body.at("/errors/message_reference/_errors")) {
        if ("MESSAGE_REFERENCE_UNKNOWN_MESSAGE".equals(error.path("code").asText())) {
          return true;
        }
      }
    }
    return code == 10008;
  }

  static boolean snowflake(String value) {
    if (!value.matches("[1-9][0-9]{0,19}")) {
      return false;
    }
    try {
      Long.parseUnsignedLong(value);
      return true;
    } catch (final NumberFormatException invalid) {
      return false;
    }
  }
}
