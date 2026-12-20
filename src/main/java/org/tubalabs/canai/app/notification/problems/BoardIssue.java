package org.tubalabs.canai.app.notification.problems;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import org.tubalabs.canai.app.notification.OperationalAlert;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.problems.Problem;

record BoardIssue(Area area, String identity, String subject, String description) {
  enum Area {
    TICKETS, HISTORY, BRANCHES, MCP, STORAGE
  }

  static BoardIssue ticket(Problem problem) {
    final String key = problem.problemId();
    if ("board-history".equals(key)) {
      return new BoardIssue(Area.HISTORY, key, "Board history", "Synchronization needs attention");
    }
    final String subject = Arrays.stream(key.split("/"))
        .filter(part -> part.matches("CA-[0-9]{6}-[A-HJ-NP-Z2-9]{6}"))
        .findFirst().orElse("Tickets and knowledge");
    return new BoardIssue(Area.TICKETS, key, subject, "New ticket or knowledge problem");
  }

  UUID fingerprint() {
    return UUID.nameUUIDFromBytes((area + "/" + identity).getBytes(StandardCharsets.UTF_8));
  }

  OperationalAlert alert(UUID occurrence) {
    return new OperationalAlert(Event.BOARD_PROBLEM, "problem/" + occurrence, subject,
        description, "problems");
  }
}
