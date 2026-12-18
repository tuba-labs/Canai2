package org.tubalabs.canai.app.ticket.execution;

import java.time.Instant;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

record TicketWorkCandidate(BoardBaseDbo board, TicketGitRepoStorage store, TicketMetadata ticket,
                           Tier tier, Instant cutoff, Instant heartbeat) {
  Kind kind() {
    final TicketSubState step = ticket.status() == TicketStatus.TODO
        ? TicketWorkEligibility.initialStep(ticket) : ticket.ticketSubState().orElseThrow();
    return step == TicketStatus.RUNNING.substate().DESIGNING ? Kind.DESIGN : Kind.WRITE;
  }

  enum Kind {
    DESIGN, WRITE
  }

  Key key() {
    return new Key(board.id(), ticket.id());
  }

  enum Tier {
    RECOVERY, NEEDS_INPUT, TODO
  }

  record Key(String boardId, TicketId ticketId) {
  }
}
