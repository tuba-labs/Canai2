package org.tubalabs.canai.board.knowledge.audit;

import java.util.Optional;
import java.util.UUID;

/** The agent proposes. A separate, explicit decision changes the catalog. */
public record AuditFinding(UUID entry, Action action, Role role, Verdict verdict, String reason,
                           String path, int line, String replacement, Optional<UUID> mergeInto) {
  public enum Action {
    KEEP, REWRITE, MERGE, DELETE
  }

  public enum Role {
    PRODUCT, LESSON, NEITHER
  }

  public enum Verdict {
    CONFLICT, PARTIAL, UNVERIFIED, SUPPORTED
  }

  public AuditFinding {
    if ((action == Action.MERGE) != mergeInto.isPresent()
        || mergeInto.filter(entry::equals).isPresent()
        || (action == Action.MERGE || action == Action.REWRITE) == replacement.isBlank()
        || reason.isBlank() || path.isBlank() != (line == 0)
        || path.isBlank() && verdict != Verdict.UNVERIFIED) {
      throw new IllegalArgumentException("Invalid audit finding.");
    }
    replacement = replacement.replace("\r\n", "\n").replace('\r', '\n');
  }
}
