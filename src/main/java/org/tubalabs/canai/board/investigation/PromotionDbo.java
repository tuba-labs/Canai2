package org.tubalabs.canai.board.investigation;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record PromotionDbo(@NonNull UUID turnId, @NonNull UUID id, int number,
                           @NonNull TicketId ticketId, boolean published,
                           Optional<Instant> publishedAt) {
  public PromotionDbo(UUID turnId, UUID id, int number, TicketId ticketId, boolean published) {
    this(turnId, id, number, ticketId, published, Optional.empty());
  }
}
