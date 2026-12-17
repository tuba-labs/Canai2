package org.tubalabs.canai.board.ticket.persistence;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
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

  public List<Issue> pending() {
    final List<Issue> issues = new ArrayList<>();
    for (final TicketMetadata ticket : store.tickets().listActive()) {
      if (ticket.type() == TicketType.IMPLEMENTATION && ticket.responseVersion() > 0) {
        try {
          issue(ticket.id(), Optional.empty()).ifPresent(issues::add);
        } catch (final NoSuchElementException e) {
          // The ticket was deleted after it was listed.
        }
      }
    }
    return List.copyOf(issues);
  }

  public List<Issue> blockers(List<ReleaseMemberDbo> members) {
    return members.stream().flatMap(member ->
        issue(member.included(), Optional.of(member)).stream()).toList();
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
    blockers(members).stream().findFirst().ifPresent(issue -> {
      throw new TicketOptimisticLockingException(issue.explanation());
    });
    action.run();
  }

  private Optional<Issue> issue(TicketId id, Optional<ReleaseMemberDbo> member) {
    return store.readConsistently(id, () -> {
      final TicketMetadata ticket = store.metadata(id);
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
      final ManualTestReadiness readiness = ManualTestReadiness.check(store, ticket);
      if (readiness == ManualTestReadiness.NO_GOALS) {
        return Optional.of(new Issue(ticket, "Add a testable goal and record its result."));
      }
      if (readiness == ManualTestReadiness.FAILED) {
        return Optional.of(new Issue(ticket,
            "Manual testing failed. Revert or send back to Codex."));
      }
      if (readiness == ManualTestReadiness.INCOMPLETE) {
        return Optional.of(new Issue(ticket, "Manual testing is incomplete."));
      }
      if (!ticket.ready()) {
        return Optional.of(new Issue(ticket, "Mark this ticket Ready for history."));
      }
      return Optional.empty();
    });
  }
}
