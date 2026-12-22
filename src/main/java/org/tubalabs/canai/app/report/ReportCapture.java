package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.report.ReportSnapshot.Goal;
import org.tubalabs.canai.app.report.ReportSnapshot.Status;
import org.tubalabs.canai.app.report.video.VideoCapture;
import org.tubalabs.canai.app.settings.BlogSettingsDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.evidence.TicketLifecycle;
import org.tubalabs.canai.board.ticket.evidence.TicketSummary.Closure;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

/** Freeze public evidence after the write, before another edit can replace a test response. */
public record ReportCapture(BoardBaseDbo board, BoardSettingsManager settings,
                            TicketGitRepoStorage store) {
  public boolean record(TicketId id) {
    final TicketMetadata ticket = store.metadata(id);
    if (ticket.health().isPresent() || !ticket.type().implementation()
        || ticket.responseVersion() == 0) {
      return false;
    }
    final Optional<UUID> exchange = store.tested(id, ticket.responseVersion())
        .filter(merge -> merge.inputs().filter(refs -> refs.tag().isEmpty()).isPresent())
        .flatMap(TicketMergeDbo::reportExchange);
    try {
      if (exchange.isPresent()) {
        final BlogSettingsDbo blog = settings.blog(board);
        final ReportJournal journal = new ReportJournal(store.checkout(), board);
        if (journal.publication(id)
            .filter(post -> !post.separateRepository().equals(blog.separateRepository()))
            .isPresent()) {
          return false;
        }
        if (ticket.status() == TicketStatus.TEST) {
          new VideoCapture(board, store.checkout()).testing(id, ticket.responseVersion(),
              exchange.get(), blog);
        }
        if (blog.publish()) {
          return capture(ticket, exchange.get(), journal);
        }
      }
      return false;
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private boolean capture(TicketMetadata ticket, UUID exchange, ReportJournal journal)
      throws IOException {
    final TicketLifecycle life = TicketLifecycle.read(store, ticket);
    final List<Goal> goals = store.goals().list(ticket.id(), false).stream()
        .map(goal -> store.testResponses().find(ticket.id(), goal.id(), ticket.responseVersion())
            .filter(result -> result.testedGoalText().equals(goal.text()))
            .map(result -> new Goal(goal.text(), result.result(), Optional.of(result.created())))
            .orElseGet(() -> new Goal(goal.text(), TestResult.NOT_TESTED, Optional.empty())))
        .toList();
    final Optional<Status> status = status(life, goals);
    if (status.isEmpty()) {
      return false;
    }
    final Optional<TicketId> replacement = status.get() == Status.WITHDRAWN
        ? life.merge().flatMap(TicketMergeDbo::replacement) : Optional.empty();
    final ReportSnapshot.Update update = new ReportSnapshot.Update(
        store.lastActivity(ticket.id()), status.get(), goals, replacement);
    return journal.append(ticket, exchange, update);
  }

  private static Optional<Status> status(TicketLifecycle life, List<Goal> goals) {
    final TicketMetadata ticket = life.ticket();
    final boolean passed = !goals.isEmpty()
        && goals.stream().allMatch(goal -> goal.result() == TestResult.PASSED);
    if (life.closure() == Closure.REVERTED) {
      return Optional.of(Status.WITHDRAWN);
    }
    if (life.closure() == Closure.COMPLETED && passed) {
      return Optional.of(Status.ARCHIVED);
    }
    if (ticket.ticketSubState().filter(TicketStatus.RUNNING.substate().REVERTING::equals)
        .isPresent()) {
      return Optional.of(Status.REVERT_PENDING);
    }
    if (ticket.ticketSubState().filter(TicketStatus.RUNNING.substate().IMPLEMENTING::equals)
        .isPresent()) {
      return Optional.of(Status.CORRECTION);
    }
    if (ticket.status() != TicketStatus.TEST) {
      return Optional.empty();
    }
    if (goals.stream().anyMatch(goal -> goal.result() == TestResult.FAILED)) {
      return Optional.of(Status.REJECTED);
    }
    if (passed) {
      return Optional.of(Status.APPROVED);
    }
    return Optional.of(ticket.responseVersion() == 1 ? Status.TESTING : Status.RESUBMITTED);
  }
}
