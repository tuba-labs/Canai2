package org.tubalabs.canai.app.ticket.execution;

import java.time.Instant;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

record TicketWorkCandidate(BoardBaseDbo board, TicketGitRepoStorage store, TicketMetadata ticket,
                           Tier tier, Instant cutoff, Instant heartbeat) {
  Key key() {
    return new Key(board.id(), ticket.id());
  }

  enum Tier {
    RECOVERY, NEEDS_INPUT, TODO
  }

  record Key(String boardId, TicketId ticketId) {
  }
}
