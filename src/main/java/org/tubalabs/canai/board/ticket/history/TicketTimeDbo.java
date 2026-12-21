package org.tubalabs.canai.board.ticket.history;

import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

/** A change in how ticket time is spent, independent of the workflow's step history. */
public record TicketTimeDbo(@NonNull TicketId ticketId, @NonNull UUID id,
                            long ticketVersion, @NonNull OffsetDateTime at,
                            @NonNull Phase phase) implements TicketChild {
  public enum Phase {
    READY, QUEUED, MERGE_QUEUE, WORKING, NEEDS_INPUT, PAUSED, MANUAL_TEST, DONE
  }
}
