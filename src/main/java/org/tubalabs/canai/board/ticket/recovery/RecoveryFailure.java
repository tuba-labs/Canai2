package org.tubalabs.canai.board.ticket.recovery;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.diagnostic.TicketDiagnostics;
import org.tubalabs.canai.board.ticket.diagnostic.TicketExplanation;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Resolve one parked attempt from workflow records, never from error text. */
public record RecoveryFailure(UUID attempt, Kind kind, Optional<TicketExplanation> diagnostic) {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();

  public enum Kind {
    INVALID_REPLY, EXECUTION, CLEANUP, PREPARATION, APPROVAL
  }

  public static Optional<RecoveryFailure> current(TicketGitRepoStorage store,
      TicketMetadata ticket) {
    if (ticket.status() != TicketStatus.RUNNING || ticket.ready()) {
      return Optional.empty();
    }
    final TicketId id = ticket.id();
    final TicketDiagnostics diagnostics = new TicketDiagnostics(store);
    if (ticket.ticketSubState().filter(STEPS.CANCELING::equals).isPresent()) {
      return store.cancellations().current(id).filter(TicketCancellationDbo::failed)
          .map(job -> new RecoveryFailure(job.exchange().orElseThrow(), Kind.CLEANUP,
              diagnostics.cleanup(job)));
    }
    if (releaseDecision(ticket)) {
      return release(store.history().transitions(id));
    }
    return parkedBlocker(store, ticket)
        .map(item -> new RecoveryFailure(item.reference(),
            item.kind() == TicketBlocker.Kind.INVALID_REPLY ? Kind.INVALID_REPLY : Kind.EXECUTION,
            diagnostics.explain(ticket, item)));
  }

  /** Cards need the same parked exchange without loading the full diagnostic. */
  public static Optional<UUID> executionAttempt(TicketGitRepoStorage store, TicketMetadata ticket) {
    if (releaseDecision(ticket) || ticket.ticketSubState().filter(STEPS.CANCELING::equals)
        .isPresent()) {
      return Optional.empty();
    }
    return parkedBlocker(store, ticket)
        .filter(item -> item.kind() == TicketBlocker.Kind.EXECUTION_ERROR)
        .map(TicketBlocker::reference);
  }

  private static boolean releaseDecision(TicketMetadata ticket) {
    return ticket.releaseCandidate().isPresent() && ticket.ticketSubState()
        .filter(step -> step == STEPS.PREPARATION_FAILED || step == STEPS.AWAITING_ACCEPTANCE)
        .isPresent();
  }

  private static Optional<TicketBlocker> parkedBlocker(TicketGitRepoStorage store,
      TicketMetadata ticket) {
    if (ticket.status() != TicketStatus.RUNNING || ticket.ready()) {
      return Optional.empty();
    }
    return store.blocker(ticket.id()).filter(item -> item.kind() != TicketBlocker.Kind.INTERVIEW)
        .filter(item -> store.currentRetry(ticket.id()).isEmpty());
  }

  private static Optional<RecoveryFailure> release(List<TicketTransitionDbo> changes) {
    if (!changes.isEmpty()) {
      final TicketTransitionDbo last = changes.getLast();
      if (last.step().filter(STEPS.PREPARATION_FAILED::equals).isPresent()) {
        return Optional.of(new RecoveryFailure(last.id(), Kind.PREPARATION, Optional.empty()));
      }
      if (last.step().filter(STEPS.AWAITING_ACCEPTANCE::equals).isPresent() && changes.size() > 1
          && changes.get(changes.size() - 2).step().filter(STEPS.RELEASING::equals).isPresent()) {
        return Optional.of(new RecoveryFailure(last.id(), Kind.APPROVAL, Optional.empty()));
      }
    }
    return Optional.empty();
  }
}
