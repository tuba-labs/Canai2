package org.tubalabs.canai.app.dream;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.knowledge.DreamFinding;

@Builder(toBuilder = true)
public record DreamReviewDbo(UUID run, UUID id, DreamFinding finding, State state,
                             Optional<Instant> decided, String previous, String expected,
                             String survivor, String retained, Optional<String> publicSummary) {
  public DreamReviewDbo(UUID run, UUID id, DreamFinding finding, State state,
      Optional<Instant> decided, String previous, String expected, String survivor,
      String retained) {
    this(run, id, finding, state, decided, previous, expected, survivor, retained,
        Optional.empty());
  }

  public enum State {
    PENDING, REGRESSION, REJECTED, DISMISSED, STALE, APPROVING, AUTOMATING,
    ACCEPTED, LOGGING, AUTOMATIC
  }

  public String label() {
    return switch (state) {
      case PENDING -> "Needs review";
      case REGRESSION -> "Possible regression";
      case DISMISSED -> "Investigation acknowledged";
      case REJECTED -> "Rejected";
      case STALE -> "Skipped · entry changed or conflicting proposal";
      case ACCEPTED -> publicSummary.isPresent() ? "Accepted for publication" : "Accepted";
      case AUTOMATIC -> "Automatically approved";
      default -> "Recording decision";
    };
  }

  public boolean unfinished() {
    return state == State.APPROVING || state == State.AUTOMATING || state == State.LOGGING;
  }

  UUID entry() {
    return finding.target().orElse(id);
  }

  DreamReviewDbo transition(State next) {
    return toBuilder().state(next).build();
  }
}
