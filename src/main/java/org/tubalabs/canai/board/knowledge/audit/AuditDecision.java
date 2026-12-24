package org.tubalabs.canai.board.knowledge.audit;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding.Action;

/** Only the reviewed source can be retired. A merge also checks the displayed destination. */
public record AuditDecision(Action action, Optional<UUID> target, String targetRevision,
                            String summary, String body, boolean confirmed) {
  public AuditDecision {
    if (action == null || (action == Action.MERGE) != target.isPresent()
        || target.isPresent() && targetRevision.isBlank()) {
      throw new IllegalArgumentException("Choose an action and a valid merge destination.");
    }
    if ((action == Action.DELETE || action == Action.MERGE) && !confirmed) {
      throw new IllegalArgumentException("Confirm removal of the original entry.");
    }
    if (action == Action.MERGE || action == Action.REWRITE) {
      summary = summary.strip();
      body = body.replace("\r\n", "\n").replace('\r', '\n');
      if (summary.isBlank() || body.isBlank()) {
        throw new IllegalArgumentException("Enter a summary and the complete replacement text.");
      }
    }
  }

  public boolean removesOriginal() {
    return action == Action.MERGE || action == Action.DELETE;
  }
}
