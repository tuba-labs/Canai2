package org.tubalabs.canai.board.ticket.attachments;

import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** The stable attachment references inserted into ticket text. */
public final class TicketAttachmentReferences {
  private static final Pattern REFERENCE = Pattern.compile(
      "\\$\\{attachment:([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})}");

  private TicketAttachmentReferences() {
  }

  public static Matcher matcher(String text) {
    return REFERENCE.matcher(text);
  }

  public static boolean malformed(String text) {
    return REFERENCE.matcher(text).replaceAll("").contains("${attachment:");
  }

  public static Set<UUID> in(String text) {
    return REFERENCE.matcher(text).results().map(match -> UUID.fromString(match.group(1)))
        .collect(Collectors.toUnmodifiableSet());
  }
}
