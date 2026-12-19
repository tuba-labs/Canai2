package org.tubalabs.canai.http.ticket;

import java.time.Instant;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.http.ticket.TicketDraftSession.Key;

record RestartDraftDbo(Key key, TicketId candidate, Optional<TicketId> registered,
                       Optional<Release> release) {
  record Release(Instant openedAt, String sourceBranch) {
  }
}
