package org.tubalabs.canai.board.ticket.persistence.files;

import java.util.Map;

/** A summary of a committed transaction, derived identically on replay and on append. */
public enum TicketChange {
  CREATED, MOVED, COMMENT, COMMENT_EDIT, COMMENT_DELETE, TEST_RESULT, INTERVIEW, DESIGN,
  AGENT_REPLY, AGENT_REQUEST,
  GOALS, ATTACHMENT, UPDATED;

  static TicketChange from(TicketEvent event, Map<String, String> before) {
    if (event.sequence() == 1) {
      return event.operation().equals("create") ? CREATED : UPDATED;
    }
    TicketChange change = event.removals().stream().anyMatch(key -> key.startsWith("comments/"))
        ? COMMENT_DELETE : UPDATED;
    for (final String key : event.writes().keySet()) {
      final TicketChange candidate = kind(key, before);
      // Prefer the main action over accompanying records such as uploads.
      if (candidate.compareTo(change) < 0) {
        change = candidate;
      }
    }
    return change;
  }

  private static TicketChange kind(String key, Map<String, String> before) {
    final int slash = key.indexOf('/');
    return switch (slash < 0 ? key : key.substring(0, slash)) {
      case "transitions" -> MOVED;
      case "comments" -> before.containsKey(key) ? COMMENT_EDIT : COMMENT;
      case "responses" -> TEST_RESULT;
      case "input", "questions" -> INTERVIEW;
      case "design.md" -> DESIGN;
      case "prompts" -> key.endsWith("/response.yml") ? AGENT_REPLY
          : key.endsWith("/request.yml") ? AGENT_REQUEST : UPDATED;
      case "testableGoals" -> GOALS;
      case "attachments" -> ATTACHMENT;
      default -> UPDATED;
    };
  }
}
