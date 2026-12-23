package org.tubalabs.canai.board.investigation;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.tubalabs.canai.board.investigation.Conversation.LiveEntry;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;

/** Visible discussion only. Excludes prompts, tool traffic, progress and attachment contents. */
public final class DiscussionText {
  private DiscussionText() {
  }

  public static List<String> messages(Conversation chat) {
    if (chat.header().privateChat()) {
      throw new InvestigationConflict("Unavailable investigation.");
    }
    return download(chat).toList();
  }

  /** Only for the current chat's own download. Passage search always uses messages. */
  public static Stream<String> download(Conversation chat) {
    return chat.turns().stream().mapMulti(DiscussionText::messages);
  }

  private static void messages(Turn turn, Consumer<String> messages) {
    add(messages, "User", turn.text());
    for (final LiveEntry entry : turn.live()) {
      switch (entry.item().kind()) {
        case USER -> add(messages, "User", entry.text());
        case REPLY -> add(messages, "Assistant", entry.text());
        case PROGRESS -> { }
      }
    }
    add(messages, "Assistant", turn.answer());
  }

  private static void add(Consumer<String> messages, String role, String value) {
    if (!value.isBlank()) {
      messages.accept(role + ": " + EvidenceText.safe(value));
    }
  }
}
