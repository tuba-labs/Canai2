package org.tubalabs.canai.integration.notification.slack;

import static org.tubalabs.canai.integration.notification.slack.SlackMessage.escape;
import static org.tubalabs.canai.integration.notification.slack.SlackMessage.label;
import static org.tubalabs.canai.integration.notification.slack.SlackMessage.plain;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.tubalabs.canai.integration.notification.BlogPost;
import org.tubalabs.canai.integration.notification.Notification;

final class SlackBlog {
  private SlackBlog() {
  }

  static void render(Map<String, Object> body, Notification message, BlogPost post) {
    final List<Map<String, Object>> blocks = new ArrayList<>();
    body.put("blocks", blocks);
    final URI article = message.article().orElseThrow();
    if (message.bodyReply()) {
      body.put("text", plain(post.body(), 7000) + "\n" + escape(article.toASCIIString()));
      final String text = plain(post.body(), 7000);
      for (int start = 0; start < text.length();) {
        int end = Math.min(text.length(), start + 3000);
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
          end--;
        }
        final int entity = text.lastIndexOf('&', end - 1);
        if (entity >= start && text.indexOf(';', entity) >= end) {
          end = entity;
        }
        blocks.add(Map.of("type", "section", "text", label(text.substring(start, end))));
        start = end;
      }
      blocks.add(link(article, "Read the article"));
      return;
    }
    final String excerpt = plain(message.excerpt(), 240);
    final String title = plain(message.headline(), 512);
    body.put("text", excerpt + "\n" + title
        + post.video().map(url -> "\n" + escape(url.toASCIIString())).orElse(""));
    blocks.add(Map.of("type", "section", "text", label(excerpt)));
    blocks.add(Map.of("type", title.length() <= 150 ? "header" : "section", "text", label(title)));
    post.video().ifPresent(url -> blocks.add(link(url, "Watch on YouTube")));
    message.testUrl().ifPresent(url ->
        SlackMessage.addLink(body, blocks, url.toASCIIString(), "Open test"));
    for (final String image : post.images()) {
      blocks.add(Map.of("type", "image", "image_url", article.resolve(image).toASCIIString(),
          "alt_text", "Screenshot from " + title));
    }
  }

  private static Map<String, Object> link(URI url, String action) {
    return Map.of("type", "section", "text", Map.of("type", "mrkdwn",
        "verbatim", true, "text", "<" + escape(url.toASCIIString()) + "|" + action + ">"));
  }
}
