package org.tubalabs.canai.app.ticket.execution;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.tubalabs.canai.app.board.data.BoardReadiness.Source;
import org.tubalabs.canai.app.ticket.execution.DependencyGate.Decision;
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

record DependencyCheckout(TicketGitRepoStorage store, GitMerges git, GitTicketWorkspace workspace,
                          Path repo, Path directory) {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();

  Decision check(TicketMetadata ticket, List<TicketMergeDbo> required) {
    final TicketId id = ticket.id();
    final List<TicketRefreshDbo> history = store.refreshes().history(id);
    if (history.stream().anyMatch(item -> item.outcome() == Outcome.STARTED)) {
      return new Decision("Unfinished refresh. Inspect the preserved checkout and use "
          + "Refresh from testing to recover.", true);
    }
    final Optional<TicketMergeDbo> merge = store.merges().find(id, TicketMergeDbo.key(id));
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
    final Decision decision = inspect(pins, required);
    if (!decision.stale()) {
      return decision;
    }
    final String reason = decision.reason() + " ";
    if (merge.flatMap(TicketMergeDbo::verified).isPresent()
        && ticket.ticketSubState().filter(STEPS.MERGING::equals).isPresent()) {
      return new Decision(reason + "Check the verified merge and publication before retrying.",
          false);
    }
    final Optional<String> blocker = blocker(id);
    if (blocker.isPresent()) {
      return new Decision(reason + blocker.get(), false);
    }
    final String key = requirements(required);
    final List<TicketRefreshDbo> matching = history.stream()
        .filter(item -> item.requirements().equals(key)).toList();
    if (matching.stream().anyMatch(TicketRefreshDbo::automatic)) {
      final String advice = switch (matching.getLast().outcome()) {
        case CONFLICT -> "Resolve conflicting changes in the ticket workspace.";
        case FAILED -> "Refresh failed. Check the preserved checkout and Git refs.";
        default -> "Review the preserved checkout.";
      };
      return new Decision(reason + "Automatic refresh already attempted. " + advice
          + " Use Refresh from testing.", true);
    }
    return new Decision(reason + "Refresh from testing when idle.", true, true, List.of());
  }

  private Decision inspect(List<Pin> pins, List<TicketMergeDbo> required) {
    Decision result = new Decision("", false);
    for (final Pin pin : pins.stream().distinct().toList()) {
      for (final TicketMergeDbo change : required) {
        final Membership membership = git.inspect(repo, pin, change.inputs().orElseThrow().target(),
            change.verified().orElseThrow());
        if (membership == Membership.MISSING) {
          return new Decision("Checkout is missing or reverted " + change.ticketId()
              + ". Review the diff and restore the required change.", false);
        }
        if (membership == Membership.OUTDATED) {
          result = new Decision("Checkout predates " + change.ticketId() + ".", true);
        }
      }
    }
    return result;
  }

  private Optional<String> blocker(TicketId id) {
    final Optional<TicketInputDbo> interview = store.input().current(id);
    if (interview.isPresent() && !interview.get().readyToResume()) {
      return Optional.of("Finish the interview before refreshing.");
    }
    if (interview.isEmpty() && store.blocker(id).isPresent() && store.currentRetry(id).isEmpty()) {
      return Optional.of("Resolve the failed operation and request a retry first.");
    }
    return workspace.refreshBlocker(directory);
  }

  private static String requirements(List<TicketMergeDbo> required) {
    return required.stream()
        .map(change -> change.ticketId() + "=" + change.verified().orElseThrow())
        .sorted().collect(Collectors.joining(","));
  }

  void refresh(TicketMetadata ticket, Source source, List<TicketMergeDbo> required,
      boolean automatic, Instant cutoff) {
    final TicketId id = ticket.id();
    final String branch = TicketBranchName.forTicket(ticket);
    if (ticket.version() != store.metadata(id).version()
        || ticket.ticketSubState().filter(step -> step == STEPS.DESIGNING
            || step == STEPS.IMPLEMENTING || step == STEPS.MERGING).isEmpty()
        || source.branches().testingBranch().filter(branch::equals).isPresent()
        || source.branches().deploymentBranch().filter(branch::equals).isPresent()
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
        requirements(required), source.commit());
    new CheckoutRefresh(store, workspace, repo, directory, branch).run(attempt, design, () -> {
      final List<Pin> pins = workspace.pins(repo, directory, branch, Optional.empty());
      if (!inspect(pins, required).allowed()) {
        throw new GitCheckoutException("Replacement is missing required changes.");
      }
    });
  }
}
