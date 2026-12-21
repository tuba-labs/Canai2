package org.tubalabs.canai.integration.notification.slack;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse;
import org.tubalabs.canai.integration.notification.NotificationProvider.Issue;
import org.tubalabs.canai.integration.notification.NotificationProvider.Result;
import org.tubalabs.canai.integration.notification.NotificationProvider.Status;

final class SlackResponse {
  private SlackResponse() {
  }

  static Result read(ConvertibleClientHttpResponse response, String channel, boolean reply)
      throws IOException {
    final int http = response.getStatusCode().value();
    if (http == 429 || http == 503) {
      return retry(response.getHeaders());
    }
    if (http == 401 || http == 403) {
      return Result.unavailable(http == 401 ? Issue.CREDENTIAL : Issue.PERMISSION);
    }
    if (http != 200) {
      return Result.failure(http >= 400 && http < 500 && http != 408
          ? Status.UNAVAILABLE : Status.UNKNOWN);
    }
    final JsonNode body = response.bodyTo(JsonNode.class);
    if (body == null || !body.path("ok").isBoolean()) {
      return Result.failure(Status.UNKNOWN);
    }
    if (!body.path("ok").booleanValue()) {
      return error(body.path("error").textValue(), reply, response.getHeaders());
    }
    if (!channel.equals(body.path("channel").textValue())) {
      return Result.failure(Status.UNKNOWN);
    }
    return SlackReceipt.parse(channel + ":" + body.path("ts").textValue())
        .map(receipt -> Result.delivered(receipt.id())).orElse(Result.failure(Status.UNKNOWN));
  }

  private static Result error(String error, boolean reply, HttpHeaders headers) {
    return switch (error) {
      case "thread_not_found", "message_not_found" ->
          Result.failure(reply ? Status.MISSING_PARENT : Status.UNAVAILABLE);
      case "ratelimited", "rate_limited", "service_unavailable", "team_added_to_org",
          "request_timeout" -> retry(headers);
      case "invalid_auth", "not_authed", "account_inactive", "token_expired", "token_revoked" ->
          Result.unavailable(Issue.CREDENTIAL);
      case "missing_scope", "no_permission", "access_denied", "restricted_action",
          "posting_to_channel_denied", "restricted_action_thread_locked" ->
          Result.unavailable(Issue.PERMISSION);
      case "channel_not_found", "not_in_channel", "is_archived" ->
          Result.unavailable(Issue.CHANNEL);
      case null -> Result.failure(Status.UNKNOWN);
      // Slack explicitly allows partial success for internal_error and fatal_error.
      case "", "internal_error", "fatal_error", "duplicate_message_not_found" ->
          Result.failure(Status.UNKNOWN);
      default -> Result.failure(Status.UNAVAILABLE);
    };
  }

  private static Result retry(HttpHeaders headers) {
    try {
      final int seconds = Integer.parseInt(headers.getFirst(HttpHeaders.RETRY_AFTER));
      return Result.retryAfter(Math.max(0, seconds));
    } catch (final NumberFormatException invalid) {
      return Result.failure(Status.RETRY);
    }
  }
}
