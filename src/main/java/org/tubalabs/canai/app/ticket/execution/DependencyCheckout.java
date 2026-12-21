package org.tubalabs.canai.app.ticket.execution;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.GitMerges.Membership;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Pin;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Refresh;

record DependencyCheckout(TicketGitRepoStorage store, GitMerges git,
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
      pins = pins(ticket, merge);
    } catch (final GitCheckoutException failure) {
      return new Decision("Checkout verification inconclusive for " + history.prerequisites()
          + ". Check the ticket branch and its base." + summary, State.MANUAL);
    }
    final Decision decision = inspect(pins, required, source);
    if (decision.allowed()) {
      return decision;
    }
    final String reason = decision.reason() + summary;
    if (!decision.stale()) {
      return new Decision(reason, State.MANUAL);
    }
    if (merge.flatMap(TicketMergeDbo::verified).isPresent() && integrating(ticket, merge)) {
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
    if (integrating(ticket, merge)) {
      merge.ifPresent(item -> {
        pins.add(new Pin(repo, item.source()));
        item.inputs().ifPresent(refs -> pins.add(Pin.testing(repo, refs.target())));
        item.verified().ifPresent(head -> pins.add(new Pin(repo, head)));
      });
    }
    return pins;
  }

  private static boolean integrating(TicketMetadata ticket, Optional<TicketMergeDbo> merge) {
    return ticket.ticketSubState().filter(step -> step == STEPS.MERGING
        || step == STEPS.MICRO_IMPLEMENTATION || step == STEPS.IMPLEMENTING
        && merge.flatMap(TicketMergeDbo::publicationIteration)
        .filter(iteration -> iteration == ticket.responseVersion() + 1).isPresent()).isPresent();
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
            || step == STEPS.MICRO_IMPLEMENTATION || step == STEPS.MERGING).isPresent()
        && source.branches().testingBranch().filter(branch::equals).isEmpty()
        && source.branches().deploymentBranch().filter(branch::equals).isEmpty();
  }

  private Decision inspect(List<Pin> pins, List<TicketMergeDbo> required, Source source) {
    Decision result = new Decision("", State.ALLOWED);
    final Pin testing = Pin.testing(repo, source.commit());
    for (final Pin pin : pins.stream().distinct().toList()) {
      if (pin.equals(testing)) {
        continue;
      }
      for (final TicketMergeDbo change : required) {
        final Membership membership;
        try {
          membership = git.inspect(repo, pin, change.inputs().orElseThrow().target(),
              change.verified().orElseThrow());
        } catch (final GitCheckoutException failure) {
          return new Decision("Checkout verification inconclusive for " + change.ticketId()
              + ". Check Git history and the ticket branch.", State.MANUAL);
        }
        if (membership == Membership.OUTDATED) {
          if (result.allowed()) {
            result = new Decision("Checkout predates " + change.ticketId() + ".", State.REFRESH);
          }
        } else if (membership != Membership.RETAINED) {
          return new Decision(DependencyEvidence.failure(membership,
              "Checkout for " + change.ticketId()), State.MANUAL);
        }
      }
    }
    return result;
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
      if (!inspect(pins, required, source).allowed()) {
        throw new GitCheckoutException("Replacement is missing required commits.");
      }
    });
  }
}
