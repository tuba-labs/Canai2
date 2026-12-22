package org.tubalabs.canai.board.ticket.prompts;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

/** Per-entry revision index for this invocation, including entries discoverable by search. */
public record TicketKnowledgeContextDbo(TicketId ticketId, UUID id, Map<UUID, String> revisions,
                                        Optional<Set<UUID>> supplied)
    implements TicketChild {
  public TicketKnowledgeContextDbo(TicketId ticketId, UUID id, Map<UUID, String> revisions) {
    this(ticketId, id, revisions, Optional.empty());
  }

  public TicketKnowledgeContextDbo {
    supplied = supplied == null ? Optional.empty() : supplied.map(Set::copyOf);
    revisions = Map.copyOf(revisions);
  }
}
