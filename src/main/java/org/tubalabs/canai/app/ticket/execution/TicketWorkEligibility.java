package org.tubalabs.canai.app.ticket.execution;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Tier;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;

final class TicketWorkEligibility {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();

  private TicketWorkEligibility() {
  }

  static boolean canInspect(TicketMetadata ticket) {
    return ticket.status() == TicketStatus.RUNNING
        || (ticket.type() == TicketType.IMPLEMENTATION && ticket.status() == TicketStatus.TODO
            && ticket.ready());
  }

  static boolean needsWorkspace(TicketMetadata ticket) {
    return ticket.status() == TicketStatus.TODO || ticket.ticketSubState()
        .filter(step -> step == STEPS.DESIGNING || step == STEPS.IMPLEMENTING).isPresent();
  }

  static boolean hasActiveLease(Optional<TicketLeaseDbo> lease, Instant now, Instant cutoff) {
    return lease.filter(value -> value.heartbeat().isAfter(cutoff)
        || value.child().filter(child -> !child.canRecover(now)).isPresent()).isPresent();
  }

  static TicketSubState initialStep(TicketMetadata ticket) {
    return ticket.skipDesign() ? STEPS.IMPLEMENTING : STEPS.DESIGNING;
  }

  static boolean canContinue(TicketMetadata ticket, TicketSubState step, Set<String> available) {
    if (step == STEPS.DESIGNING) {
      return available.contains(ticket.suggestedDesignEngine().harness());
    }
    return step == STEPS.IMPLEMENTING
        && available.contains(ticket.suggestedImplementationEngine().harness());
  }

  static Readiness cancellation(Optional<TicketCancellationDbo> job) {
    return new Readiness(job.filter(value -> value.state() == State.QUEUED).isPresent(),
        job.filter(value -> value.state() == State.RUNNING).isPresent());
  }

  record Readiness(boolean ready, boolean recoverable) {
    Optional<Tier> tier(boolean hasLease, Instant lastHeartbeat, Instant cutoff) {
      if ((recoverable || (ready && hasLease)) && !lastHeartbeat.isAfter(cutoff)) {
        return Optional.of(Tier.RECOVERY);
      }
      return ready ? Optional.of(Tier.NEEDS_INPUT) : Optional.empty();
    }
  }
}
