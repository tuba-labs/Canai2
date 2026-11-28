package org.tubalabs.canai.board.ticket.memory;

import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record TicketMemoryCategoryDbo(
    @NonNull TicketId ticketId,
    @NonNull UUID id,
    @NonNull String categoryId,
    @NonNull String userId,
    @NonNull OffsetDateTime timestamp) implements TicketChild {

  public TicketMemoryCategoryDbo {
    if (!id.equals(TicketMemoryIds.category(ticketId, categoryId))) {
      throw new IllegalArgumentException("Category association ID differs from its target.");
    }
    TicketFields.user(userId);
  }
}
