package org.tubalabs.canai.integration.notification.discord;

import com.fasterxml.jackson.databind.JsonNode;
import org.tubalabs.canai.integration.notification.NotificationProvider.Result;
import org.tubalabs.canai.integration.notification.NotificationProvider.Status;

final class DiscordResponse {
  static final Result REJECTED_TOKEN =
      Result.unavailable("Discord rejected the credential. Replace the bot token.");
  private final int status;
  private final JsonNode body;
  private final int code;

  DiscordResponse(int status, JsonNode body) {
    this.status = status;
    this.body = body;
    final JsonNode error = body.path("code");
    code = error.isInt() ? error.intValue() : 0;
  }

  boolean rejectedToken() {
    return status == 401 || (status == 400 || status == 403 || status == 404)
        && (code == 50014 || code == 10012);
  }

  boolean rateLimited() {
    return status == 429 || status == 400 && (code == 20016 || code == 20028 || code == 20029);
  }

  Result interpret(String channel, boolean reply) {
    if (status >= 200 && status < 300) {
      final String id = body.path("id").asText("");
      final boolean matches = !body.has("channel_id")
          || channel.equals(body.get("channel_id").asText());
      return snowflake(id) && matches
          ? Result.delivered(id) : Result.failure(Status.UNKNOWN);
    }
    if (status >= 500 || status == 408 || status == 400 && code == 130000) {
      return Result.failure(Status.RETRY);
    }
    if (rejectedToken()) {
      return REJECTED_TOKEN;
    }
    if (code == 160002 || code == 160009) {
      return Result.unavailable("Allow Read Message History in the bot’s channel permissions "
          + "so it can reply to the announcement.");
    }
    if (status == 403 || code == 50001 || code == 50013) {
      return Result.unavailable("Check the Discord bot’s channel permissions. Allow View Channel, "
          + "Send Messages, Embed Links and Read Message History.");
    }
    if (reply && (status == 400 || status == 404) && missingMessage()) {
      return Result.failure(Status.MISSING_PARENT);
    }
    if (status == 404 || code == 10003) {
      return Result.unavailable("Discord channel missing. Check the channel ID or choose another.");
    }
    return Result.unavailable("Discord rejected the message. Check the channel type and settings.");
  }

  private boolean missingMessage() {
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
