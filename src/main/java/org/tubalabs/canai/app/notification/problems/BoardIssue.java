package org.tubalabs.canai.app.notification.problems;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import org.tubalabs.canai.app.board.data.BoardTicketProblems;
import org.tubalabs.canai.app.notification.OperationalAlert;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.problems.Problem;

record BoardIssue(Area area, UUID fingerprint, String subject, String description) {
  BoardIssue(Area area, String identity, String subject, String description) {
    this(area, UUID.nameUUIDFromBytes((area + "/" + identity).getBytes(StandardCharsets.UTF_8)),
        subject, description);
  }

  enum Area {
    TICKETS, KNOWLEDGE_LINKS, HISTORY, BRANCHES, MCP, STORAGE, PROMPT
  }

  static BoardIssue ticket(Problem problem) {
    final String key = problem.problemId();
    if ("board-history".equals(key)) {
      return new BoardIssue(Area.HISTORY, key, "Board history", "Synchronization needs attention");
    }
    if (BoardTicketProblems.KNOWLEDGE_UNAVAILABLE.equals(key)) {
      return new BoardIssue(Area.TICKETS, key, "Knowledge", "Cannot read knowledge categories");
    }
    final String subject = Arrays.stream(key.split("/"))
        .filter(part -> part.matches("CA-[0-9]{6}-[A-HJ-NP-Z2-9]{6}"))
        .findFirst().orElse("Tickets and knowledge");
    if (key.startsWith(subject + "/memory/") || key.startsWith(subject + "/category/")) {
      return new BoardIssue(Area.KNOWLEDGE_LINKS, key, subject, "Missing knowledge reference");
    }
    return new BoardIssue(Area.TICKETS, key, subject, "New ticket or knowledge problem");
  }

  OperationalAlert alert(UUID occurrence) {
    return new OperationalAlert(Event.BOARD_PROBLEM, "problem/" + occurrence, subject,
        description, "problems");
  }
}
