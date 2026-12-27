package org.tubalabs.canai.app.dream;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record DreamReviewDbo(UUID run, UUID id, DreamFinding finding, State state,
                             Optional<Instant> decided, String previous, String expected,
                             String survivor, String retained, Optional<String> publicSummary,
                             Optional<Dismissal> dismissal, Optional<TicketId> ticket,
                             Optional<Result> result, Optional<DreamFinding> original,
                             Optional<String> group) {
  public DreamReviewDbo(UUID run, UUID id, DreamFinding finding, State state,
      Optional<Instant> decided, String previous, String expected, String survivor,
      String retained) {
    this(run, id, finding, state, decided, previous, expected, survivor, retained,
        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
        Optional.empty(), Optional.empty());
  }

  public enum Dismissal {
    INVALID_FINDING("Invalid finding"), ALREADY_FIXED("Already fixed");

    private final String label;

    Dismissal(String label) {
      this.label = label;
    }

    public String label() {
      return label;
    }
  }

  public enum Result {
    SAVED, CONFLICT, UNCHANGED, FAILED
  }

  public enum State {
    PENDING, CATEGORY_REVIEW, MERGED, REGRESSION, REJECTED, DISMISSED, STALE, APPROVING, AUTOMATING,
    ACCEPTED, LOGGING, AUTOMATIC, UPDATE_KNOWLEDGE, FIX_REGRESSION
  }

  public String label() {
    return switch (state) {
      case CATEGORY_REVIEW -> "Sent to category review";
      case MERGED -> "Merged into " + finding.category();
      case PENDING -> "Needs review";
      case REGRESSION -> "Possible regression";
      case DISMISSED -> dismissal.map(reason -> "Dismissed · " + reason.label())
          .orElse("Investigation acknowledged");
      case UPDATE_KNOWLEDGE -> "Resolved · Update knowledge";
      case FIX_REGRESSION -> "Resolved · Fix regression";
      case REJECTED -> "Rejected";
      case STALE -> "Skipped · entry changed or conflicting proposal";
      case ACCEPTED -> publicSummary.isPresent()
          ? "Approved by a person for publication" : "Approved by a person";
      case AUTOMATIC -> "Automatically approved";
      default -> "Recording decision";
    };
  }

  public String category() {
    return group.orElse(finding.category());
  }

  public boolean open() {
    return state == State.PENDING || state == State.REGRESSION;
  }

  public boolean proposal() {
    return finding.kind() == DreamFinding.Kind.CATEGORY
        && finding.action() == DreamFinding.Action.CREATE;
  }

  public boolean editable() {
    return state == State.PENDING && !proposal() && !finding.removal();
  }

  public boolean canAcceptAsLesson() {
    return state == State.PENDING && finding.kind() == DreamFinding.Kind.PRODUCT
        && (finding.action() == DreamFinding.Action.CREATE
        || finding.action() == DreamFinding.Action.UPDATE);
  }

  public boolean asLesson() {
    return finding.kind() == DreamFinding.Kind.LESSON
        && original.filter(item -> item.kind() == DreamFinding.Kind.PRODUCT).isPresent();
  }

  public DreamReviewDbo edit(String category, String summary, String content) {
    final DreamFinding next = finding.toBuilder().category(category).summary(summary)
        .content(content).build();
    return toBuilder().finding(next).original(original.or(() -> Optional.of(finding))).build();
  }

  public boolean unfinished() {
    return state == State.APPROVING || state == State.AUTOMATING || state == State.LOGGING;
  }

  public UUID entry() {
    return finding.target().orElse(id);
  }

  DreamReviewDbo transition(State next) {
    return toBuilder().state(next).build();
  }
}
