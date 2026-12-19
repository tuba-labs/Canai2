package org.tubalabs.canai.board.ticket.memory;

import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record ConnectedMemoryDbo(
    @NonNull TicketId ticketId,
    @NonNull UUID id,
    @NonNull String memoryId,
    @NonNull String userId,
    @NonNull OffsetDateTime timestamp) implements TicketChild {

  public ConnectedMemoryDbo {
    if (!id.equals(TicketMemoryIds.memory(ticketId, memoryId))) {
      throw new IllegalArgumentException("Product knowledge link ID differs from its target.");
    }
    TicketFields.user(userId);
  }
}
