package org.tubalabs.canai.http;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.board.data.TicketUsage;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.history.WorkflowHistory;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo.Verdict;
import org.tubalabs.canai.board.ticket.testablegoal.ManualTestResults;

record ManualTestCard(Optional<OffsetDateTime> arrival, String cost, String tooltip,
                      ManualTestResults goals, long aiPassed, long aiFailed, long unverified,
                      boolean unable, boolean eligible) {
  static ManualTestCard read(TicketGitRepoStorage store, TicketMetadata ticket,
      TicketCostEstimator estimator) {
    final ManualTestResults goals = ManualTestResults.read(store, ticket);
    final List<AiTestDbo> tests = store.aiTests().current(ticket);
    final long passed = tests.stream().filter(test -> test.verdict() == Verdict.PASSED).count();
    final long failed = tests.stream().filter(test -> test.verdict() == Verdict.FAILED).count();
    final boolean unable = tests.stream()
        .anyMatch(test -> test.verdict() == Verdict.UNABLE_TO_TEST);
    final boolean eligible = store.testing().eligible(ticket);
    final long missing = ticket.type().implementation()
        ? goals.total() - passed - failed : 0;
    final TicketUsage usage = TicketUsage.summarize(
        estimator.estimateRuns(store.prompts().history(ticket.id())));
    final BoardCost cost = BoardCost.from(usage);
    return new ManualTestCard(arrival(store, ticket.id()), cost.amount(), cost.tooltip(), goals,
        passed, failed, missing, unable, eligible);
  }

  private static Optional<OffsetDateTime> arrival(TicketGitRepoStorage store, TicketId id) {
    try {
      return WorkflowHistory.currentTestEntry(store.history().transitions(id),
          () -> store.timeLog().history(id));
    } catch (final TicketDataException unavailable) {
      return Optional.empty();
    }
  }
}
