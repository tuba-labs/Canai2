package org.tubalabs.canai.board.ticket.persistence;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;

/** Allow one fresh exchange per implementation step, even across a board restart. */
public record TestingRetries(TicketGitRepoStorage store) {
  public void unavailable(TicketLeaseDbo lease, TicketDiagnosticDbo diagnostic,
      String explanation) {
    final TicketId id = lease.ticketId();
    store.readConsistently(id, () -> {
      store.leases().check(lease);
      if (!id.equals(diagnostic.ticketId()) || !store.currentReply(id, diagnostic.id())
          || store.prompts().exchange(id, diagnostic.id())
              .filter(item -> item.request().type().integratesTesting()).isEmpty()
          || store.metadata(id).ready() || store.blocker(id).isPresent()
          || store.retry(id, diagnostic.id()).isPresent()) {
        throw new TicketOptimisticLockingException("The implementation reply changed.");
      }
      final boolean exhausted = alreadyRetried(id);
      final String status = exhausted ? "The automatic testing tool retry was already used."
          : "Testing tool unavailable. One automatic retry queued.";
      final TicketWorkFailureDbo failure = new TicketWorkFailureDbo(id, diagnostic.id(),
          explanation + "\n\n" + status, Kind.AGENT);
      if (exhausted) {
        store.recordWorkFailure(failure, Optional.of(diagnostic));
      } else {
        store.queueAutomaticRetry(failure, diagnostic, 1);
      }
      return null;
    });
  }

  private boolean alreadyRetried(TicketId id) {
    final List<TicketTransitionDbo> changes = store.history().transitions(id);
    final long entered = changes.isEmpty() ? 0 : changes.getLast().ticketVersion();
    return store.prompts().history(id).reversed().stream()
        .map(item -> item.request())
        .filter(request -> request.type().integratesTesting())
        .flatMap(request -> store.retry(id, request.id()).stream())
        .filter(retry -> retry.ticketVersion() > entered)
        .anyMatch(retry -> retry.automaticTestingRetry().isPresent());
  }
}
