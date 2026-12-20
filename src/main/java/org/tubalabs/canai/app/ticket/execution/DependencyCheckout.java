package org.tubalabs.canai.app.ticket.execution;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.board.data.BoardReadiness.Source;
import org.tubalabs.canai.app.ticket.execution.DependencyGate.Decision;
import org.tubalabs.canai.app.ticket.execution.DependencyGate.Decision.State;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo.Outcome;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitMerges.Membership;
import org.tubalabs.canai.integration.git.GitMerges.Membership.Status;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Pin;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Refresh;

record DependencyCheckout(TicketGitRepoStorage store, DependencyVerification verification,
                          GitTicketWorkspace workspace, Path repo, Path directory) {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();

  Decision check(TicketMetadata ticket, List<TicketMergeDbo> required, Source source,
      List<TicketRefreshDbo> attempts) {
    final TicketId id = ticket.id();
    final CheckoutRecoveryHistory history = new CheckoutRecoveryHistory(attempts, required);
    final Optional<TicketRefreshDbo> unfinished = history.unfinished();
    if (unfinished.isPresent()) {
      final String reason = "Unfinished refresh for " + history.prerequisites() + ". "
          + (unfinished.get().automatic() ? "Automatic" : "Manual") + " refresh was interrupted.";
      return recovery(ticket, source, history, List.of(), reason, false);
    }
    final Optional<TicketMergeDbo> merge = store.merges().find(id, TicketMergeDbo.key(id));
    final List<TicketRefreshDbo> matching = history.matching();
    final String summary = CheckoutRecoveryHistory.summary(matching);
    final List<Pin> pins;
    try {
      pins = ticket.status() == TicketStatus.RUNNING ? pins(ticket, merge) : List.of();
    } catch (final GitCheckoutException failure) {
      return new Decision("Checkout verification inconclusive for " + history.prerequisites()
          + ". Check the ticket branch and its base." + summary, State.MANUAL);
    }
    final Decision decision = inspect(ticket, pins, required, history, source, merge);
    if (decision.allowed() || decision.review().isPresent()) {
      return decision;
    }
    final String reason = decision.reason() + summary;
    if (!decision.stale()) {
      return new Decision(reason, State.MANUAL);
    }
    if (merge.flatMap(TicketMergeDbo::verified).isPresent()
        && ticket.ticketSubState().filter(STEPS.MERGING::equals).isPresent()) {
      return new Decision(reason + " Check the verified merge and publication before retrying.",
          State.MANUAL);
    }
    return recovery(ticket, source, history, pins, reason, matching.isEmpty());
  }

  private List<Pin> pins(TicketMetadata ticket, Optional<TicketMergeDbo> merge) {
    final Optional<String> rework = merge.filter(item -> item.reworkExchange().isPresent())
        .map(TicketMergeDbo::source);
    final List<Pin> pins = new ArrayList<>(workspace.pins(repo, directory,
        TicketBranchName.forTicket(ticket), rework));
    if (ticket.ticketSubState().filter(STEPS.MERGING::equals).isPresent()) {
      merge.ifPresent(item -> {
        pins.add(new Pin(repo, item.source()));
        item.inputs().ifPresent(refs -> pins.add(Pin.testing(repo, refs.target())));
        item.verified().ifPresent(head -> pins.add(new Pin(repo, head)));
      });
    }
    return pins;
  }

  private Decision recovery(TicketMetadata ticket, Source source, CheckoutRecoveryHistory history,
      List<Pin> pins, String reason, boolean automatic) {
    if (!refreshable(ticket, source)) {
      return new Decision(reason + " Check the ticket branch and current workflow step.",
          State.MANUAL);
    }
    final Optional<String> blocker = blocker(ticket.id());
    if (blocker.isPresent()) {
      return new Decision(reason + " " + blocker.get(), State.MANUAL);
    }
    return new Decision(reason + (automatic ? " Automatic refresh available when idle."
        : " Use Refresh from testing."), automatic ? State.AUTOMATIC : State.REFRESH,
        List.of(), Optional.of(history.revision(source, pins)));
  }

  private static boolean refreshable(TicketMetadata ticket, Source source) {
    final String branch = TicketBranchName.forTicket(ticket);
    return ticket.status() == TicketStatus.RUNNING && ticket.ticketSubState()
        .filter(step -> step == STEPS.DESIGNING || step == STEPS.IMPLEMENTING
            || step == STEPS.MERGING).isPresent()
        && source.branches().testingBranch().filter(branch::equals).isEmpty()
        && source.branches().deploymentBranch().filter(branch::equals).isEmpty();
  }

  private Decision inspect(TicketMetadata ticket, List<Pin> pins, List<TicketMergeDbo> required,
      CheckoutRecoveryHistory history, Source source, Optional<TicketMergeDbo> merge) {
    Decision result = new Decision("", State.ALLOWED);
    final Pin testing = Pin.testing(repo, source.commit());
    final List<Pin> inputs = new ArrayList<>(List.of(testing));
    inputs.addAll(pins);
    for (final Pin pin : inputs.stream().distinct().toList()) {
      for (final TicketMergeDbo change : required) {
        final Membership membership;
        try {
          membership = pin.equals(testing) ? verification.testing().get(change)
              : verification.inspect(pin, change);
          if (verification.accepted(ticket, pin, change, membership)) {
            continue;
          }
        } catch (final GitCheckoutException failure) {
          return new Decision("Checkout verification inconclusive for " + change.ticketId()
              + ". Check Git history and the prerequisite diff.", State.MANUAL);
        }
        if (membership.status() == Status.AMBIGUOUS) {
          if (result.allowed() || result.stale()) {
            result = review(ticket, change, membership, pin, history.revision(source, pins),
                source, merge);
          }
        } else if (membership.status() == Status.OUTDATED) {
          if (result.allowed()) {
            result = new Decision("Checkout predates " + change.ticketId() + ".", State.REFRESH);
          }
        } else {
          return new Decision(DependencyVerification.failure(membership,
              "Checkout for " + change.ticketId()), State.MANUAL);
        }
      }
    }
    return result;
  }

  private Decision review(TicketMetadata ticket, TicketMergeDbo change, Membership comparison,
      Pin pin, UUID checkout, Source source, Optional<TicketMergeDbo> merge) {
    final String reason = "Review changes to prerequisite " + change.ticketId() + ".";
    if (!TicketWorkEligibility.canInspect(ticket)
        || store.repairs().pending(ticket.id()).isPresent()
        || store.blocker(ticket.id()).isPresent() && store.currentRetry(ticket.id()).isEmpty()
        && store.input().current(ticket.id()).filter(TicketInputDbo::readyToResume).isEmpty()) {
      return new Decision(reason + " Resolve pending work first.", State.MANUAL);
    }
    final boolean merging = ticket.ticketSubState().filter(STEPS.MERGING::equals).isPresent();
    if (merging && (merge.isEmpty() || workspace.refreshBlocker(directory).isPresent()
        || !workspace.published(repo, directory, TicketBranchName.forTicket(ticket),
            merge.orElseThrow().source()))) {
      return new Decision(reason + " Check the published branch and workspace.", State.MANUAL);
    }
    final String context = ticket + "|" + checkout + "|" + merge + "|"
        + store.metadata(change.ticketId());
    final boolean implementing = ticket.ticketSubState().filter(STEPS.IMPLEMENTING::equals)
        .isPresent();
    final boolean correctable = store.blocker(ticket.id()).isEmpty() && (implementing
        || merging && merge.flatMap(TicketMergeDbo::verified)
            .filter(head -> verification.git().includes(repo, source.commit(), head)).isEmpty());
    final DependencyReview request = DependencyReview.of(change, pin.revision(), source.commit(),
        comparison, context, correctable);
    return new Decision(reason, State.MANUAL, List.of(), Optional.empty(), Optional.of(request));
  }

  private Optional<String> blocker(TicketId id) {
    if (store.repairs().pending(id).isPresent()) {
      return Optional.of("Wait for the repair attempt to finish.");
    }
    final Optional<TicketInputDbo> interview = store.input().current(id);
    if (interview.isPresent() && !interview.get().readyToResume()) {
      return Optional.of("Finish the interview before refreshing.");
    }
    if (interview.isEmpty() && store.blocker(id).isPresent() && store.currentRetry(id).isEmpty()) {
      return Optional.of("Resolve the failed operation and request a retry first.");
    }
    return workspace.refreshBlocker(directory);
  }

  void refresh(TicketMetadata ticket, Source source, List<TicketMergeDbo> required,
      boolean automatic, Instant cutoff) {
    final TicketId id = ticket.id();
    final String branch = TicketBranchName.forTicket(ticket);
    if (ticket.version() != store.metadata(id).version()
        || !refreshable(ticket, source)
        || !store.leases().idle(id, cutoff)) {
      throw new TicketOptimisticLockingException("Check ticket branches and wait for idle work.");
    }
    blocker(id).ifPresent(reason -> {
      throw new TicketOptimisticLockingException(reason);
    });
    final boolean design = ticket.ticketSubState().filter(STEPS.DESIGNING::equals).isPresent();
    if (!automatic) {
      for (final TicketRefreshDbo prior : store.refreshes().history(id)) {
        if (prior.outcome() == Outcome.STARTED) {
          workspace.recoverRefresh(repo, directory, branch,
              new Refresh(prior.id(), prior.testing(), design));
          store.refreshes().fail(prior, Outcome.INTERRUPTED);
        }
      }
    }
    final TicketRefreshDbo attempt = store.refreshes().reserve(ticket, automatic,
        CheckoutRecoveryHistory.requirements(required), source.commit());
    new CheckoutRefresh(store, workspace, repo, directory, branch).run(attempt, design, () -> {
      final List<Pin> pins = workspace.pins(repo, directory, branch, Optional.empty());
      final CheckoutRecoveryHistory history = new CheckoutRecoveryHistory(List.of(), required);
      if (!inspect(ticket, pins, required, history, source, Optional.empty()).allowed()) {
        throw new GitCheckoutException("Replacement is missing required changes.");
      }
    });
  }
}
