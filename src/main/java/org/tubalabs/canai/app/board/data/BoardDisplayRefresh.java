package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Finish the paused display jobs before allowing the first new view. */
@Service
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class BoardDisplayRefresh {
  private final Optional<BoardSynchronization> synchronization;
  private final BoardTicketManager tickets;
  private final BoardTicketMaintenance maintenance;
  private final RestartAdmission admission;

  public void reconnect(BoardBaseDbo board) throws IOException {
    try (final Permit permit = admission.background()
        .orElseThrow(() -> new IOException("Board refresh unavailable during restart."))) {
      if (synchronization.isPresent()) {
        synchronization.orElseThrow().reconnect(board);
      } else {
        tickets.refresh(board);
      }
      final TicketGitRepoStorage store = tickets.forBoard(board);
      if (store.retryNeeded(false) || store.retryNeeded(true)) {
        throw new IOException("Ticket data could not be refreshed.");
      }
      maintenance.refreshed(board, store);
    }
  }
}
