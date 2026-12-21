package org.tubalabs.canai.board.ticket.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

/** Send a failed first merge back to implementation without discarding its source commit. */
public record MergeRework(TicketGitRepoStorage store) {
  /** Consume a validated build_conflict while the reporting worker still owns the ticket. */
  public void recordConflict(TicketLeaseDbo lease, UUID exchange, String explanation) {
    recordConflict(lease, exchange, explanation, Optional.empty());
  }

  public void recordConflict(TicketLeaseDbo lease, UUID exchange, String explanation,
      Optional<TicketDiagnosticDbo> diagnostic) {
    final TicketId id = lease.ticketId();
    store.readConsistently(id, () -> {
      store.leases().check(lease);
      final TicketDbo ticket = store.tickets().find(id).orElseThrow();
      if (!store.currentReply(id, exchange) || store.blocker(id).isPresent()
          || store.prompts().diagnostic(id, exchange).isPresent()) {
        throw new TicketOptimisticLockingException("The merge reply changed.");
      }
      final TicketWorkFailureDbo failure = new TicketWorkFailureDbo(id, exchange, explanation,
          Kind.BUILD_CONFLICT);
      final Optional<TicketMergeDbo> merge = eligible(ticket.metadata())
          .filter(saved -> saved.reworkExchange().isEmpty())
          .filter(saved -> store.merges().find(id, TicketMergeDbo.automaticReworkKey(id))
              .isEmpty());
      if (merge.isPresent()) {
        queue(ticket, merge.orElseThrow(), exchange, Optional.of(failure), diagnostic);
      } else {
        store.recordWorkFailure(failure, diagnostic);
      }
      return null;
    });
  }

  public boolean available(TicketMetadata ticket, UUID exchange) {
    return pending(ticket, exchange).isPresent();
  }

  private Optional<TicketMergeDbo> pending(TicketMetadata ticket, UUID exchange) {
    final TicketId id = ticket.id();
    if (store.leases().current(id).isPresent() || store.recoveries().linked(id, exchange)
        || store.blocker(id).filter(blocker -> blocker.kind() == TicketBlocker.Kind.EXECUTION_ERROR
            && blocker.reference().equals(exchange)).isEmpty()
        || store.prompts().workFailure(id, exchange)
            .filter(failure -> failure.kind() == Kind.BUILD_CONFLICT).isEmpty()) {
      return Optional.empty();
    }
    return eligible(ticket);
  }

  private Optional<TicketMergeDbo> eligible(TicketMetadata ticket) {
    final TicketId id = ticket.id();
    if (ticket.status() != TicketStatus.RUNNING || ticket.ready() || ticket.responseVersion() != 0
        || ticket.releaseCandidate().isPresent() || ticket.ticketSubState()
            .filter(step -> step == TicketStatus.RUNNING.substate().MERGING).isEmpty()
        || store.currentRetry(id).isPresent()) {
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
      return queue(current, saved, exchange, Optional.empty(), Optional.empty());
    });
  }

  private TicketDbo queue(TicketDbo current, TicketMergeDbo saved, UUID exchange,
      Optional<TicketWorkFailureDbo> automaticRework, Optional<TicketDiagnosticDbo> diagnostic) {
    final TicketDbo next = current.toBuilder().ready(true)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build();
    return store.beginIntegration(next, saved.toBuilder().reworkExchange(Optional.of(exchange))
        .build(), List.of(), automaticRework, diagnostic);
  }
}
