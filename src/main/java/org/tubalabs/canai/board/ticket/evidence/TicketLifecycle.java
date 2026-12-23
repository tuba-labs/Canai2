package org.tubalabs.canai.board.ticket.evidence;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.evidence.TicketSummary.Closure;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.persistence.MaintenanceResults;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

/** Classifies the final transition in the current lifecycle. Never serialize this record. */
public record TicketLifecycle(TicketMetadata ticket, List<TicketTransitionDbo> transitions,
                       List<TicketCancellationDbo> cancellations, Optional<TicketMergeDbo> merge,
                       Optional<String> tested, boolean acceptedMaintenance) {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();

  public static TicketLifecycle read(TicketGitRepoStorage store, TicketMetadata ticket) {
    return new TicketLifecycle(ticket, store.history().transitions(ticket.id()),
        store.cancellations().history(ticket.id()),
        store.merges().find(ticket.id(), TicketMergeDbo.key(ticket.id())),
        store.tested(ticket.id(), ticket.responseVersion())
            .filter(item -> item.inputs().filter(refs -> refs.tag().isEmpty()).isPresent())
            .flatMap(TicketMergeDbo::verified),
        ticket.maintenance().isPresent() && new MaintenanceResults(store).accepted(ticket));
  }

  public Closure closure() {
    if (ticket.status() != TicketStatus.DONE) {
      return Closure.ACTIVE;
    }
    if (!consistent()) {
      return Closure.UNKNOWN;
    }
    final TicketTransitionDbo closing = transitions.getLast();
    if (closing.failedRun().isPresent()) {
      return Closure.ARCHIVED_FAILURE;
    }
    if (transitions.size() < 2) {
      return Closure.UNKNOWN;
    }
    final TicketTransitionDbo previous = transitions.get(transitions.size() - 2);
    if (ticket.type() == TicketType.TEST_FEATURE) {
      if (cancellations.stream().anyMatch(job -> job.state() == State.CANCELED
          && job.ticketVersion() == closing.ticketVersion())) {
        return Closure.CANCELED;
      }
      return previous.status() == TicketStatus.TEST && ticket.responseVersion() > 0
          ? Closure.COMPLETED : Closure.UNKNOWN;
    }
    if (ticket.type() == TicketType.MAINTENANCE) {
      if (previous.status() == TicketStatus.TEST) {
        return acceptedMaintenance ? Closure.COMPLETED : Closure.UNKNOWN;
      }
      return previous.status() == TicketStatus.RUNNING ? Closure.CANCELED : Closure.UNKNOWN;
    }
    if (ticket.type() == TicketType.RELEASE_CANDIDATE) {
      if (accepted()) {
        return Closure.RELEASE_ACCEPTED;
      }
      return previous.step().filter(step -> step == STEPS.AWAITING_ACCEPTANCE
          || step == STEPS.PREPARATION_FAILED || step == STEPS.RELEASING).isPresent()
          ? Closure.RELEASE_ABANDONED : Closure.UNKNOWN;
    }
    if (previous.step().filter(STEPS.CANCELING::equals).isPresent()
        && cancellations.stream().anyMatch(job -> job.state() == State.CANCELED
        && job.ticketVersion() == closing.ticketVersion())) {
      return Closure.CANCELED;
    }
    if (previous.step().filter(STEPS.REVERTING::equals).isPresent()
        && merge.filter(item -> item.withdrawalOf().isPresent() && item.verified().isPresent())
            .isPresent()) {
      return Closure.REVERTED;
    }
    if (tested.isEmpty() || transitions.stream().filter(t -> t.status() == TicketStatus.TEST)
        .count() != ticket.responseVersion()) {
      return Closure.UNKNOWN;
    }
    if (previous.status() == TicketStatus.TEST) {
      return merge.isEmpty() || merge.flatMap(TicketMergeDbo::verified).equals(tested)
          ? Closure.COMPLETED : Closure.UNKNOWN;
    }
    if (previous.step().filter(STEPS.REVERTING::equals).isPresent() && transitions.size() >= 3
        && transitions.get(transitions.size() - 3).status() == TicketStatus.TEST
        && merge.filter(item -> tested.get().equals(item.source()))
            .filter(item -> item.inputs().filter(refs -> refs.tag().isEmpty()).isPresent())
            .flatMap(TicketMergeDbo::verified).filter(head -> !head.equals(tested.get()))
            .isPresent()) {
      return Closure.REVERTED;
    }
    return Closure.UNKNOWN;
  }

  boolean accepted() {
    final int archive = transitions.size() - (ticket.status() == TicketStatus.DONE ? 2 : 1);
    if (archive < 1 || !consistent() || transitions.getLast().failedRun().isPresent()
        || transitions.get(archive).step().filter(STEPS.ARCHIVING::equals).isEmpty()
        || transitions.get(archive - 1).step().filter(STEPS.RELEASING::equals).isEmpty()) {
      return false;
    }
    final ReleaseCandidate candidate = ticket.releaseCandidate().orElseThrow();
    return merge.flatMap(TicketMergeDbo::inputs)
        .filter(refs -> refs.source().equals(candidate.commitId())
            && refs.sourceBranch().equals(candidate.sourceBranch())
            && refs.targetBranch().equals(candidate.targetBranch())
            && refs.tag().filter(candidate.tagName()::equals).isPresent()).isPresent();
  }

  private boolean consistent() {
    long version = 0;
    for (final TicketTransitionDbo transition : transitions) {
      if (transition.ticketVersion() <= version || transition.ticketVersion() > ticket.version()) {
        return false;
      }
      version = transition.ticketVersion();
    }
    return !transitions.isEmpty() && transitions.getLast().status() == ticket.status()
        && transitions.getLast().step().equals(ticket.ticketSubState());
  }
}
