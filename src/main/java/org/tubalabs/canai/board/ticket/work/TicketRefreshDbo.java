package org.tubalabs.canai.board.ticket.work;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.git.MergeRefs;

/** One reservation and its outcome. The ID also identifies the preserved Git checkout. */
@Builder(toBuilder = true)
public record TicketRefreshDbo(TicketId ticketId, UUID id, long ticketVersion, boolean automatic,
                               String requirements, String testing, OffsetDateTime started,
                               Optional<OffsetDateTime> finished, Outcome outcome)
    implements TicketChild {
  public enum Outcome {
    STARTED, RESTARTED, CONFLICT, FAILED, INTERRUPTED
  }

  public TicketRefreshDbo {
    Objects.requireNonNull(started);
    Objects.requireNonNull(outcome);
    if (ticketVersion < 1 || requirements.isBlank() || !MergeRefs.validCommit(testing)
        || finished.isPresent() == (outcome == Outcome.STARTED)) {
      throw new IllegalArgumentException("Invalid checkout refresh history.");
    }
  }
}
