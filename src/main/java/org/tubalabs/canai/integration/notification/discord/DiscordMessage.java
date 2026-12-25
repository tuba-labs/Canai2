package org.tubalabs.canai.integration.notification.discord;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.integration.notification.BlogPost;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;

final class DiscordMessage {
  private DiscordMessage() {
  }

  static ObjectNode render(UUID key, Notification message, Optional<String> parent) {
    final ObjectNode body = JsonNodeFactory.instance.objectNode();
    body.put("nonce", nonce(key)).put("enforce_nonce", true);
    body.putObject("allowed_mentions").put("replied_user", false).putArray("parse");
    parent.ifPresent(id -> body.putObject("message_reference")
        .put("message_id", id).put("fail_if_not_exists", true));

    final ObjectNode embed = body.putArray("embeds").addObject();
    message.testUrl().ifPresent(url -> embed.putArray("fields").addObject()
        .put("name", "Test URL").put("value", "[Open test](" + url.toASCIIString()
            .replace("(", "%28").replace(")", "%29") + ")"));
    if (message.post().isPresent()) {
      blog(message, body, embed, message.post().orElseThrow());
      return body;
    }
    embed.put("title", plain(message.title(), 256));
    embed.put("description", message.canaiLink().map(url -> "[Open in Canai](" + url + ")")
        .orElseGet(() -> plain(message.excerpt(), 1024)));
    embed.put("color", color(message.event()));
    embed.putObject("author").put("name", "Canai · " + label(message.event()));
    embed.putObject("footer").put("text", plain(message.status(), 256));
    message.article().filter(DiscordMessage::publicLink)
        .ifPresent(url -> embed.put("url", url.toASCIIString()));
    message.screenshot().filter(DiscordMessage::publicLink)
        .ifPresent(url -> embed.putObject("image").put("url", url.toASCIIString()));
    return body;
  }

  private static void blog(Notification message, ObjectNode body, ObjectNode embed, BlogPost post) {
    final URI article = message.article().filter(DiscordMessage::publicLink).orElseThrow();
    embed.put("color", color(message.event()));
    if (message.bodyReply()) {
      embed.put("description", plain(post.body(), 4096));
      embed.put("title", "Read the article").put("url", article.toASCIIString());
      return;
    }
    body.put("content", plain(message.excerpt(), 1024));
    embed.put("title", plain(message.title(), 256));
    embed.putObject("author").put("name", "Canai · " + label(message.event()));
    embed.putObject("footer").put("text", plain(message.status(), 256));
    post.video().filter(DiscordMessage::publicLink).ifPresent(url -> {
      embed.put("url", url.toASCIIString());
      embed.put("description", "[Watch on YouTube](" + url.toASCIIString() + ")");
    });
    for (final String image : post.images()) {
      final ObjectNode target = embed.has("image") ? body.withArray("embeds").addObject() : embed;
      target.putObject("image").put("url", article.resolve(image).toASCIIString());
    }
  }

  private static String label(Event event) {
    return switch (event) {
      case DREAM_FINDING -> "Dreaming";
      case PUBLICATION -> "New blog post";
      case APPROVAL -> "Approval";
      case REJECTION -> "Rejection";
      case RESUBMISSION -> "Resubmission";
      case WITHDRAWAL -> "Withdrawal";
      case HOOK_FAILURE -> "Action required";
      case NEEDS_INPUT -> "Needs human input";
      case MANUAL_TEST -> "Ready for RC";
      case EXECUTION_FAILURE -> "Execution failure";
      case TICKET_CLOSED -> "Ticket closed";
      case INVESTIGATION_ANSWER -> "Investigation answer available";
      case BOARD_PROBLEM -> "New board problem";
      case TEST -> "Connection test";
      default -> "Command started";
    };
  }

  private static int color(Event event) {
    return switch (event) {
      case APPROVAL, TEST -> 0x23845A;
      case REJECTION, WITHDRAWAL, HOOK_FAILURE, EXECUTION_FAILURE, BOARD_PROBLEM -> 0xC64C42;
      default -> 0x5865F2;
    };
  }

  private static boolean publicLink(URI url) {
    return "https".equalsIgnoreCase(url.getScheme()) && url.getHost() != null
        && url.getUserInfo() == null && url.toASCIIString().length() <= 2048;
  }

  private static String plain(String value, int limit) {
    final String text = value.strip().replace("@", "@\u200B").replace("<", "<\u200B")
        .replaceAll("([\\\\*`~_|<>\\[\\]])", "\\\\$1");
    if (text.length() <= limit) {
      return text;
    }
    final int end = Character.isHighSurrogate(text.charAt(limit - 2)) ? limit - 2 : limit - 1;
    return text.substring(0, end) + "…";
  }

  // Discord accepts at most 25 characters. Encode the full durable submission key.
  private static String nonce(UUID key) {
    final byte[] bytes = ByteBuffer.allocate(16).putLong(key.getMostSignificantBits())
        .putLong(key.getLeastSignificantBits()).array();
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }
}
