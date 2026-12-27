package org.tubalabs.canai.integration.notification.matrix;

import java.net.URI;
import java.util.Optional;
import org.tubalabs.canai.integration.notification.BlogPost;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.ReportPlacement;
import org.tubalabs.canai.integration.notification.matrix.MatrixClient.Preview;

final class MatrixMessage {
  private MatrixMessage() {
  }

  static Optional<Preview> preview(Notification message, String caption) {
    return message.post().filter(post -> !message.bodyReply() && post.imageCount() > 0)
        .map(post -> preview(post, message.article().orElseThrow(), caption));
  }

  private static Preview preview(BlogPost post, URI article, String caption) {
    final StringBuilder fallback = new StringBuilder(caption);
    for (final String image : post.images()) {
      fallback.append("\nScreenshot: ").append(article.resolve(image));
    }
    return new Preview(post, fallback.toString());
  }

  static String body(Notification message, ReportPlacement placement) {
    return content(message, placement)
        + message.testUrl().map(url -> "\nOpen test: " + url.toASCIIString()).orElse("");
  }

  private static String content(Notification message, ReportPlacement placement) {
    if (message.post().isEmpty()) {
      return message.title() + " · " + message.status() + "\n" + message.excerpt()
          + message.article().map(url -> "\n" + url).orElse("")
          + message.screenshot().map(url -> "\nScreenshot: " + url).orElse("");
    }
    final BlogPost post = message.post().orElseThrow();
    if (message.bodyReply()) {
      return report(post.body(), message.article().orElseThrow());
    }
    final boolean includeReport = placement == ReportPlacement.ANNOUNCEMENT;
    final StringBuilder text = new StringBuilder();
    if (!includeReport || !startsWithExcerpt(post.body(), message.excerpt())) {
      text.append(message.excerpt()).append('\n');
    }
    text.append(message.headline());
    if (includeReport) {
      text.append("\n\n").append(report(post.body(), message.article().orElseThrow()));
    }
    post.video().ifPresent(url -> text.append("\nWatch on YouTube: ").append(url));
    return text.toString();
  }

  private static boolean startsWithExcerpt(String body, String excerpt) {
    final String prefix = excerpt.endsWith("…") ? excerpt.substring(0, excerpt.length() - 1)
        : excerpt;
    return body.stripLeading().replaceAll("\\s+", " ").startsWith(prefix);
  }

  private static String report(String body, URI article) {
    final String text = body.codePointCount(0, body.length()) <= 6000 ? body
        : body.substring(0, body.offsetByCodePoints(0, 5999)) + "…";
    return text + "\n\n" + article;
  }
}
