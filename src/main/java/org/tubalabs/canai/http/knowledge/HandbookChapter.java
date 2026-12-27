package org.tubalabs.canai.http.knowledge;

import java.util.List;
import java.util.regex.Pattern;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;

/** Only reader-facing text crosses the download boundary. */
record HandbookChapter(String name, String instructions, List<Entry> entries) {
  private static final Pattern TICKET = Pattern.compile(
      "(?i)(?:(?:https?://[^/\\s]+)?/r/[^/\\s]+/tickets/)?CA-\\d{6}-[A-Z0-9]{6}");

  static HandbookChapter from(ReadingCategory section) {
    return new HandbookChapter(publicText(section.name()), publicText(section.instructions()),
        section.entries().stream().map(entry -> new Entry(publicText(entry.memorySummary()),
            publicText(entry.memory()))).toList());
  }

  private static String publicText(String text) {
    final String publicText = TicketAttachmentReferences.matcher(text).replaceAll("[attachment]");
    return TICKET.matcher(publicText).replaceAll("[ticket]");
  }

  record Entry(String summary, String body) {
  }
}
