package org.tubalabs.canai.board.ticket.persistence;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

/** Send a failed first merge back to implementation without discarding its source commit. */
public record MergeRework(TicketGitRepoStorage store) {
  public boolean available(TicketMetadata ticket, UUID exchange) {
    return pending(ticket, exchange).isPresent();
  }

  private Optional<TicketMergeDbo> pending(TicketMetadata ticket, UUID exchange) {
    final TicketId id = ticket.id();
    if (ticket.status() != TicketStatus.RUNNING || ticket.ready() || ticket.responseVersion() != 0
        || ticket.releaseCandidate().isPresent() || ticket.ticketSubState()
            .filter(step -> step == TicketStatus.RUNNING.substate().MERGING).isEmpty()
        || store.blocker(id).filter(blocker -> blocker.kind() == TicketBlocker.Kind.EXECUTION_ERROR
            && blocker.reference().equals(exchange)).isEmpty()
        || store.prompts().workFailure(id, exchange)
            .filter(failure -> failure.kind() == Kind.BUILD_CONFLICT).isEmpty()
        || store.leases().current(id).isPresent() || store.currentRetry(id).isPresent()) {
      return Optional.empty();
    }
    return store.merges().find(id, TicketMergeDbo.key(id))
        .filter(merge -> merge.verified().isEmpty()
            && merge.inputs().filter(refs -> refs.tag().isEmpty()).isPresent());
  }

  public void queue(TicketId id, long version, UUID exchange) {
    store.readConsistently(id, () -> {
      final TicketDbo current = store.tickets().find(id).orElseThrow();
      final TicketMergeDbo saved = pending(current.metadata(), exchange)
          .filter(merge -> current.version() == version).orElseThrow(() ->
              new TicketOptimisticLockingException("The failed merge changed."));
      final TicketDbo next = current.toBuilder().ready(true)
          .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build();
      return store.beginIntegration(next,
          saved.toBuilder().reworkExchange(Optional.of(exchange)).build());
    });
  }
}
