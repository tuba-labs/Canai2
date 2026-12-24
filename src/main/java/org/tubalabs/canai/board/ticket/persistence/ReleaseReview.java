package org.tubalabs.canai.board.ticket.persistence;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo.Verdict;
import org.tubalabs.canai.board.ticket.testablegoal.ManualTestReadiness;
import org.tubalabs.canai.board.ticket.work.ReleaseMemberDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

/** Release eligibility is evaluated again against the saved membership before tagging. */
public record ReleaseReview(TicketGitRepoStorage store) {
  public record Issue(TicketMetadata ticket, String reason) {
    public String explanation() {
      return ticket.id().value() + " " + ticket.title() + " — " + reason;
    }
  }

  public record Result(List<Issue> blockers, List<Issue> warnings) {
    public Result {
      blockers = List.copyOf(blockers);
      warnings = List.copyOf(warnings);
    }

    public boolean blocked() {
      return !blockers.isEmpty();
    }
  }

  public Result pending() {
    final List<Issue> blockers = new ArrayList<>();
    final List<Issue> warnings = new ArrayList<>();
    final boolean aiOnly = store.testing().enabled();
    for (final TicketMetadata ticket : store.tickets().listActive()) {
      if (ticket.type().implementation() && ticket.health().filter(state -> state.noChanges())
          .isEmpty() && (ticket.responseVersion() > 0 || ticket.ticketSubState()
              .filter(TicketStatus.RUNNING.substate().REVERTING::equals).isPresent())) {
        try {
          if (!store.reviewOnly(ticket.id(), ticket.responseVersion())) {
            inspect(ticket.id(), Optional.empty(), blockers, warnings, aiOnly);
          }
        } catch (final NoSuchElementException e) {
          // The ticket was deleted after it was listed.
        }
      }
    }
    return new Result(blockers, warnings);
  }

  public Optional<Result> active(TicketMetadata release, List<ReleaseMemberDbo> members) {
    final TicketSubState step = release.ticketSubState().orElseThrow();
    if (step != TicketStatus.RUNNING.substate().AWAITING_ACCEPTANCE
        && step != TicketStatus.RUNNING.substate().PREPARATION_FAILED) {
      return Optional.empty();
    }
    if (members.stream().anyMatch(member -> store.historyLoading(member.included()))) {
      final Issue loading = new Issue(release,
          "Loading ticket history. Wait for all release members before accepting.");
      return Optional.of(new Result(List.of(loading), List.of()));
    }
    return Optional.of(captured(members));
  }

  private Result captured(List<ReleaseMemberDbo> members) {
    final List<Issue> blockers = new ArrayList<>();
    final List<Issue> warnings = new ArrayList<>();
    final boolean aiOnly = store.testing().enabled();
    for (final ReleaseMemberDbo member : members) {
      inspect(member.included(), Optional.of(member), blockers, warnings, aiOnly);
    }
    return new Result(blockers, warnings);
  }

  private void inspect(TicketId id, Optional<ReleaseMemberDbo> member, List<Issue> blockers,
      List<Issue> warnings, boolean aiOnly) {
    store.readSnapshot(id, () -> {
      final TicketMetadata ticket = store.metadata(id);
      blocker(ticket, member).ifPresent(blockers::add);
      if (ticket.status() == TicketStatus.TEST) {
        if (aiOnly && store.testing().eligible(ticket)) {
          final List<AiTestDbo> tests = store.aiTests().current(ticket);
          if (tests.stream().anyMatch(test -> test.verdict() == Verdict.FAILED)) {
            warnings.add(new Issue(ticket, "AI testing failed."));
          }
          if (tests.stream().anyMatch(test -> test.verdict() == Verdict.UNABLE_TO_TEST)) {
            warnings.add(new Issue(ticket, "AI · Unable to test one or more goals."));
          }
          return null;
        }
        switch (ManualTestReadiness.check(store, ticket)) {
          case FAILED -> warnings.add(new Issue(ticket, "Manual testing failed."));
          case INCOMPLETE -> warnings.add(new Issue(ticket, "Manual testing is incomplete."));
          case NO_GOALS, PASSED -> { }
        }
      }
      return null;
    });
  }

  public void whenReady(List<ReleaseMemberDbo> members, Runnable action) {
    lock(members, 0, action);
  }

  private void lock(List<ReleaseMemberDbo> members, int index, Runnable action) {
    if (index < members.size()) {
      store.readConsistently(members.get(index).included(), () -> {
        lock(members, index + 1, action);
        return null;
      });
      return;
    }
    for (final ReleaseMemberDbo member : members) {
      blocker(store.metadata(member.included()), Optional.of(member)).ifPresent(issue -> {
        throw new TicketOptimisticLockingException(issue.explanation());
      });
    }
    action.run();
  }

  private Optional<Issue> blocker(TicketMetadata ticket, Optional<ReleaseMemberDbo> member) {
    final TicketId id = ticket.id();
    if (ticket.status() != TicketStatus.TEST) {
      final String reason = ticket.status() == TicketStatus.DONE
          ? "This ticket was closed after the candidate was built."
          : store.blocker(id).isPresent() ? "Needs input on changes already in testing."
              : "Work is still running on changes already in testing.";
      return Optional.of(new Issue(ticket, reason));
    }
    if (member.isPresent()) {
      final ReleaseMemberDbo saved = member.orElseThrow();
      if (ticket.responseVersion() != saved.iteration()
          || store.tested(id, saved.iteration()).flatMap(TicketMergeDbo::verified)
              .filter(saved.commit()::equals).isEmpty()) {
        return Optional.of(new Issue(ticket, "A different revision was tested. Start a new RC."));
      }
    }
    return Optional.empty();
  }
}
