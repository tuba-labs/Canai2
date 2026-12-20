package org.tubalabs.canai.board.ticket.work;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.git.MergeRefs;

/** A human decision on one comparison. Only approvals may follow the change onto testing. */
public record DependencyReviewDbo(TicketId ticketId, UUID id, long ticketVersion,
                                  OffsetDateTime decided, Choice choice, TicketId prerequisite,
                                  String baseline, String verified, String reviewed, String testing,
                                  String files, String diff, String feedback)
    implements TicketChild {
  public enum Choice {
    APPROVE, CORRECT
  }

  public DependencyReviewDbo {
    Objects.requireNonNull(choice);
    Objects.requireNonNull(decided);
    Objects.requireNonNull(feedback);
    if (ticketVersion < 1 || prerequisite.equals(ticketId) || files.isBlank() || diff.isBlank()
        || !List.of(baseline, verified, reviewed, testing).stream()
            .allMatch(MergeRefs::validCommit)) {
      throw new IllegalArgumentException("Incomplete prerequisite review.");
    }
  }

  public String correction() {
    return "Correct the disputed prerequisite changes and preserve the implementation. "
        + prerequisite + " (" + baseline + " to " + verified + "), reviewed at " + reviewed
        + ", testing " + testing + ".\nReviewer feedback:\n" + feedback
        + "\nAffected files:\n" + files + "\nReview diff:\n" + diff;
  }
}
