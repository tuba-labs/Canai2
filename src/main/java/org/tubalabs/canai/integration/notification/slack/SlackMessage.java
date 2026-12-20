package org.tubalabs.canai.integration.notification.slack;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.tubalabs.canai.integration.notification.Notification;

final class SlackMessage {
  private SlackMessage() {
  }

  static Map<String, Object> body(String channel, Notification message,
      Optional<SlackReceipt> parent) {
    final Map<String, Object> body = new LinkedHashMap<>();
    body.put("channel", parent.map(SlackReceipt::channel).orElse(channel));
    parent.ifPresent(receipt -> body.put("thread_ts", receipt.timestamp()));
    body.put("mrkdwn", false);
    body.put("parse", "none");
    body.put("unfurl_links", false);
    body.put("unfurl_media", false);

    final String title = plain(message.title(), 512);
    final String status = plain(message.status(), 80);
    final String excerpt = plain(message.excerpt(), 240);
    final String text = title + " · " + status + (excerpt.isBlank() ? "" : "\n" + excerpt);
    if (message.article().isEmpty()) {
      body.put("text", text);
      return body;
    }

    final String link = escape(message.article().orElseThrow().toASCIIString());
    body.put("text", text + "\n" + link);
    final List<Map<String, Object>> blocks = new ArrayList<>();
    blocks.add(Map.of("type", title.length() <= 150 ? "header" : "section", "text", label(title)));
    blocks.add(Map.of("type", "context", "elements", List.of(label(status))));
    if (!excerpt.isBlank()) {
      blocks.add(Map.of("type", "section", "text", label(excerpt)));
    }
    blocks.add(Map.of("type", "section", "text", Map.of("type", "mrkdwn",
        "verbatim", true, "text", "<" + link + "|Read the article>")));
    message.screenshot().map(URI::toASCIIString).ifPresent(url -> blocks.add(Map.of(
        "type", "image", "image_url", url, "alt_text", "Screenshot from the article")));
    body.put("blocks", blocks);
    return body;
  }

  private static Map<String, String> label(String text) {
    return Map.of("type", "plain_text", "text", text);
  }

  private static String plain(String value, int limit) {
    final String text = value.codePointCount(0, value.length()) <= limit ? value
        : value.substring(0, value.offsetByCodePoints(0, limit - 1)) + "…";
    return escape(text);
  }

  private static String escape(String text) {
    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }
}
