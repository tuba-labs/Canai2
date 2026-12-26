package org.tubalabs.canai.board.ticket;

import java.util.UUID;
import lombok.NonNull;

/** Both ends of one See link share an ID. A later re-link gets a fresh ID. */
public record TicketReferenceDbo(@NonNull TicketId ticketId, @NonNull UUID id,
                                 @NonNull TicketId target) implements TicketChild {
  public TicketReferenceDbo reverse() {
    return new TicketReferenceDbo(target, id, ticketId);
  }
}
