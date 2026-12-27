package org.tubalabs.canai.app.ticket.execution;

import java.time.Instant;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

record TicketWorkCandidate(BoardBaseDbo board, TicketGitRepoStorage store, TicketMetadata ticket,
                           Tier tier, Instant cutoff, Instant heartbeat, boolean repair) {
  TicketWorkCandidate(BoardBaseDbo board, TicketGitRepoStorage store, TicketMetadata ticket,
      Tier tier, Instant cutoff, Instant heartbeat) {
    this(board, store, ticket, tier, cutoff, heartbeat, false);
  }

  Key key() {
    return new Key(board.id(), ticket.id());
  }

  boolean implementation() {
    return TicketWorkEligibility.implementation(ticket);
  }

  enum Tier {
    RECOVERY, NEEDS_INPUT, TODO
  }

  record Key(String boardId, TicketId ticketId) {
  }
}
