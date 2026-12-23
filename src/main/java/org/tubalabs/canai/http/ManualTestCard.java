package org.tubalabs.canai.http;

import java.util.List;
import java.util.StringJoiner;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.board.data.TicketUsage;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo.Verdict;
import org.tubalabs.canai.board.ticket.testablegoal.ManualTestResults;

record ManualTestCard(String cost, String tooltip, ManualTestResults goals, long aiPassed,
                      long aiFailed, long unverified, boolean unable, boolean eligible) {
  static ManualTestCard read(TicketGitRepoStorage store, TicketMetadata ticket,
      TicketCostEstimator estimator) {
    final ManualTestResults goals = ManualTestResults.read(store, ticket);
    final List<AiTestDbo> tests = store.aiTests().current(ticket);
    final long passed = tests.stream().filter(test -> test.verdict() == Verdict.PASSED).count();
    final long failed = tests.stream().filter(test -> test.verdict() == Verdict.FAILED).count();
    final boolean unable = tests.stream()
        .anyMatch(test -> test.verdict() == Verdict.UNABLE_TO_TEST);
    final boolean eligible = store.testing().eligible(ticket);
    final long missing = ticket.type().standardImplementation()
        ? goals.total() - passed - failed : 0;
    final TicketUsage usage = TicketUsage.summarize(
        estimator.estimateRuns(store.prompts().history(ticket.id())));
    if (usage.tokens().isEmpty()) {
      return new ManualTestCard("—", "No token usage with known rates.", goals,
          passed, failed, missing, unable, eligible);
    }
    final TokenBreakdown breakdown = TokenBreakdown.from(usage);
    final StringJoiner tooltip = new StringJoiner("\n");
    tooltip.add((usage.priced() == usage.reported() ? "Tokens in estimate: " : "Reported tokens: ")
        + breakdown.totalTokens());
    breakdown.rows().forEach(row -> tooltip.add(row.label() + ": " + row.tokens()));
    tooltip.add("\nEstimated USD. Subscription allowances and credit pricing may differ.");
    if (!breakdown.note().isEmpty()) {
      tooltip.add(breakdown.note());
    }
    return new ManualTestCard(breakdown.totalCost(), tooltip.toString(), goals, passed, failed,
        missing, unable, eligible);
  }
}
