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

    if (message.post().isPresent()) {
      SlackBlog.render(body, message, message.post().orElseThrow());
      return body;
    }

    final String title = plain(message.title(), 512);
    final String status = plain(message.status(), 80);
    final Optional<String> canai = message.canaiLink();
    final String excerpt = canai.isPresent() ? "" : plain(message.excerpt(), 240);
    final String text = title + " · " + status + (excerpt.isBlank() ? "" : "\n" + excerpt);
    final Optional<String> url = message.article().map(URI::toASCIIString).or(() -> canai);
    if (url.isEmpty() && message.testUrl().isEmpty()) {
      body.put("text", text);
      return body;
    }

    body.put("text", text);
    final List<Map<String, Object>> blocks = new ArrayList<>();
    blocks.add(Map.of("type", title.length() <= 150 ? "header" : "section", "text", label(title)));
    blocks.add(Map.of("type", "context", "elements", List.of(label(status))));
    if (!excerpt.isBlank()) {
      blocks.add(Map.of("type", "section", "text", label(excerpt)));
    }
    url.ifPresent(link -> addLink(body, blocks, link,
        canai.isPresent() ? "Open in Canai" : "Read the article"));
    message.testUrl().ifPresent(link -> addLink(body, blocks, link.toASCIIString(), "Open test"));
    message.screenshot().map(URI::toASCIIString).ifPresent(image -> blocks.add(Map.of(
        "type", "image", "image_url", image, "alt_text", "Screenshot from the article")));
    body.put("blocks", blocks);
    return body;
  }

  static void addLink(Map<String, Object> body, List<Map<String, Object>> blocks, String url,
      String action) {
    final String link = escape(url);
    body.put("text", body.get("text") + "\n" + link);
    blocks.add(Map.of("type", "section", "text", Map.of("type", "mrkdwn",
        "verbatim", true, "text", "<" + link + "|" + action + ">")));
  }

  static Map<String, String> label(String text) {
    return Map.of("type", "plain_text", "text", text);
  }

  static String plain(String value, int limit) {
    final String text = value.codePointCount(0, value.length()) <= limit ? value
        : value.substring(0, value.offsetByCodePoints(0, limit - 1)) + "…";
    return escape(text);
  }

  static String escape(String text) {
    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }
}
