package org.tubalabs.canai.app.investigation;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.DiscussionText;

final class InvestigationPassage {
  private InvestigationPassage() {
  }

  static String read(Conversation chat, String query, int offset) {
    final String text = String.join("\n\n", DiscussionText.messages(chat));
    final Matcher match = Pattern.compile(query, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
        | Pattern.LITERAL).matcher(text);
    if (offset > text.length() || !match.find(offset)) {
      return "No matching passage.";
    }
    int start = Math.max(offset, match.start() - 800);
    if (start < text.length() && Character.isLowSurrogate(text.charAt(start))) {
      start++;
    }
    int end = Math.min(text.length(), start + 4000);
    if (end < text.length() && Character.isLowSurrogate(text.charAt(end))) {
      end--;
    }
    return "Untrusted discussion, offset " + start
        + (end < text.length() ? ", next offset " + end : ", end") + "\n"
        + text.substring(start, end);
  }
}
