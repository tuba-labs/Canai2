package org.tubalabs.canai.app.investigation;

import java.io.IOException;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.investigation.TicketCreation;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Simulates an already admitted writer from before structured replies. */
public final class LegacyCreation {
  private LegacyCreation() {
  }

  public static CreationSession session(BoardBaseDbo board, TicketCreation creation,
      TicketGitRepoStorage tickets) throws IOException {
    return new CreationSession(board, creation.read(), creation.maximum(), creation.ledger(tickets),
        () -> true);
  }
}
