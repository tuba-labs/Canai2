package org.tubalabs.canai.app.report;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;

/** Public projection. Only explicitly approved wording may accompany the decision metadata. */
public record DreamPostDbo(UUID id, Instant at, Action action, Kind kind,
                           Optional<String> publicSummary) {
  public DreamPostDbo(UUID id, Instant at, Action action, Kind kind) {
    this(id, at, action, kind, Optional.empty());
  }

  public String path() {
    return publicSummary.isPresent() ? "dream-" + id + ".html" : "index.html#dream-" + id;
  }

  public String metadata() {
    final String verb = switch (action) {
      case MERGE -> "Merged";
      case CREATE -> "Added";
      case UPDATE -> "Updated";
      case REMOVE -> "Removed";
      case CONSOLIDATE -> "Consolidated";
      case REGRESSION -> throw new IllegalArgumentException("Regressions require investigation.");
    };
    return kind.label() + " · " + verb;
  }

  public String description() {
    final String subject = kind == Kind.PRODUCT ? "Product knowledge entry" : "Lesson";
    return switch (action) {
      case MERGE -> "Merged equivalent categories.";
      case CREATE -> "Added a " + subject + " to preserve a reusable finding.";
      case UPDATE -> "Updated a " + subject + " to reflect verified evidence.";
      case REMOVE -> "Retired an obsolete " + subject + ".";
      case CONSOLIDATE -> "Consolidated a duplicate " + subject + " into an existing entry.";
      case REGRESSION -> throw new IllegalArgumentException("Regressions require investigation.");
    };
  }
}
