package org.tubalabs.canai.board.investigation;

import java.util.ArrayList;
import java.util.List;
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
    final List<String> messages = new ArrayList<>();
    for (final Turn turn : chat.turns()) {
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
    return List.copyOf(messages);
  }

  private static void add(List<String> messages, String role, String value) {
    if (!value.isBlank()) {
      messages.add(role + ": " + EvidenceText.safe(value));
    }
  }
}
