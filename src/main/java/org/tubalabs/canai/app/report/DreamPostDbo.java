package org.tubalabs.canai.app.report;

import java.time.Instant;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;

/** Public projection. No agent text, private titles, ticket references or evidence. */
public record DreamPostDbo(UUID id, Instant at, Action action, Kind kind) {
  public String description() {
    final String subject = kind == Kind.PRODUCT ? "Product knowledge entry" : "Lesson";
    return switch (action) {
      case CREATE -> "Added a " + subject + " to preserve a reusable finding.";
      case UPDATE -> "Updated a " + subject + " to reflect verified evidence.";
      case REMOVE -> "Retired an obsolete " + subject + ".";
      case CONSOLIDATE -> "Consolidated a duplicate " + subject + " into an existing entry.";
      case REGRESSION -> throw new IllegalArgumentException("Regressions require investigation.");
    };
  }
}
