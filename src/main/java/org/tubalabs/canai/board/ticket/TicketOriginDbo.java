package org.tubalabs.canai.board.ticket;

import java.util.UUID;
import lombok.NonNull;

/** Optional provenance only. Ticket execution never dereferences the original chat. */
public record TicketOriginDbo(@NonNull TicketId ticketId, @NonNull UUID id,
                              @NonNull UUID investigationId) implements TicketChild {
}
