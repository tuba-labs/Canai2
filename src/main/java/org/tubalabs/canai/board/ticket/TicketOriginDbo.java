package org.tubalabs.canai.board.ticket;

import java.util.Optional;
import java.util.UUID;
import lombok.NonNull;

/** Optional provenance only. Ticket execution never dereferences the original chat. */
public record TicketOriginDbo(@NonNull TicketId ticketId, @NonNull UUID id,
                              @NonNull UUID investigationId,
                              Optional<UUID> batch) implements TicketChild {
  public TicketOriginDbo {
    batch = batch == null ? Optional.empty() : batch;
  }
}
