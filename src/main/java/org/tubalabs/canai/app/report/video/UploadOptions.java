package org.tubalabs.canai.app.report.video;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Upload;

public record UploadOptions(String title, String description, String visibility, boolean kids,
                            boolean synthetic) {
  public UploadOptions {
    checkTitle(title);
    check("description", description, 4000);
    if (!Set.of("private", "unlisted", "public").contains(visibility)) {
      throw new InvalidSetting("visibility", "Choose a YouTube visibility.");
    }
  }

  static UploadOptions defaults() {
    return new UploadOptions("{caption}", "Development demo · {ticket} · Iteration {iteration}",
        "private", false, false);
  }

  Upload metadata(URI article, TicketId ticket, int iteration, String caption) {
    final String name = expand(title, ticket, iteration, caption);
    final String text = expand(description, ticket, iteration, caption)
        + "\n\n" + article;
    checkTitle(name);
    check("description", text, 5000);
    return new Upload(name, text, visibility, kids, synthetic);
  }

  private static String expand(String template, TicketId ticket, int iteration, String caption) {
    return template.replace("{ticket}", ticket.value())
        .replace("{iteration}", Integer.toString(iteration)).replace("{caption}", caption);
  }

  private static void checkTitle(String title) {
    check("title", title, 400);
    if (title.codePointCount(0, title.length()) > 100) {
      throw new InvalidSetting("title", "Keep the YouTube title within 100 characters.");
    }
  }

  private static void check(String field, String value, int maximum) {
    if (value == null || value.isBlank() || value.contains("<") || value.contains(">")
        || value.getBytes(StandardCharsets.UTF_8).length > maximum) {
      throw new InvalidSetting(field,
          "Check YouTube text length and remove any angle brackets.");
    }
  }
}
