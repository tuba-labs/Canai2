package org.tubalabs.canai.board.ticket.prompts;

import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

/** Validation failure for a saved workflow exchange at one ticket revision. */
public record TicketInvalidReplyDbo(
    @NonNull TicketId ticketId,
    @NonNull UUID id,
    long ticketVersion,
    @NonNull String reason) implements TicketChild {
  public TicketInvalidReplyDbo {
    if (ticketVersion < 1 || reason.isBlank()) {
      throw new IllegalArgumentException("A validation failure needs a ticket version and reason.");
    }
  }
}
