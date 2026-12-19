package org.tubalabs.canai.board.ticket.prompts;

import java.util.Map;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

/** Per-entry revision index for this invocation, including entries discoverable by search. */
public record TicketKnowledgeContextDbo(TicketId ticketId, UUID id, Map<UUID, String> revisions)
    implements TicketChild {
  public TicketKnowledgeContextDbo {
    revisions = Map.copyOf(revisions);
  }
}
