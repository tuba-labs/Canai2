package org.tubalabs.canai.board.ticket.work;

import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

/** Historical evidence only. No event grants execution rights. */
public record MaintenanceEventDbo(@NonNull TicketId ticketId, @NonNull UUID id,
                                  @NonNull UUID planId, long version, int iteration,
                                  @NonNull OffsetDateTime time, @NonNull Phase phase,
                                  @NonNull String detail) implements TicketChild {
  public enum Phase {
    APPROVED, CHANGES_REQUESTED, REJECTED, STARTED, APPLIED, STOPPED, VERIFIED, ACCEPTED
  }
}
