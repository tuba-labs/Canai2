package org.tubalabs.canai.app.ticket.execution;

import java.nio.file.Path;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo.Outcome;
import org.tubalabs.canai.integration.git.GitRefreshException;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Refresh;

/** Hold exclusive ticket ownership from reservation through the restart transaction. */
record CheckoutRefresh(TicketGitRepoStorage store, GitTicketWorkspace workspace, Path repo,
                       Path directory, String branch) {
  void run(TicketRefreshDbo attempt, boolean design, Runnable verify) {
    try {
      final Refresh request = new Refresh(attempt.id(), attempt.testing(), design);
      workspace.refresh(repo, directory, branch, request, () -> {
        verify.run();
        restart(attempt);
      });
    } catch (final GitRefreshException failure) {
      if (!failure.interrupted()) {
        store.refreshes().fail(attempt, Outcome.CONFLICT);
      }
      throw failure;
    } catch (final RuntimeException failure) {
      store.refreshes().fail(attempt, Outcome.FAILED);
      throw failure;
    }
  }

  private void restart(TicketRefreshDbo attempt) {
    try {
      store.restartAttempt(attempt);
    } catch (final TicketStorageException failure) {
      // If a journal remains, a restart may have been published. Preserve both checkouts
      // and the new base until the operator finishes or reverses the ticket transaction.
      final boolean pending;
      try {
        pending = store.refreshes().history(attempt.ticketId()).contains(attempt);
      } catch (final TicketStorageException inspection) {
        failure.addSuppressed(inspection);
        throw GitRefreshException.interrupted(failure);
      }
      if (pending) {
        throw failure;
      }
      throw GitRefreshException.interrupted(failure);
    }
  }
}
