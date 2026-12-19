package org.tubalabs.canai.http;

import java.util.StringJoiner;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.board.data.TicketUsage;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.testablegoal.ManualTestResults;

record ManualTestCard(String cost, String tooltip, ManualTestResults goals) {
  static ManualTestCard read(TicketGitRepoStorage store, TicketMetadata ticket,
      TicketCostEstimator estimator) {
    final ManualTestResults goals = ManualTestResults.read(store, ticket);
    final TicketUsage usage = TicketUsage.summarize(
        estimator.estimate(store.prompts().history(ticket.id())));
    if (usage.tokens().isEmpty()) {
      return new ManualTestCard("—", "No token usage with known rates.", goals);
    }
    final TokenBreakdown breakdown = TokenBreakdown.from(usage);
    final StringJoiner tooltip = new StringJoiner("\n");
    tooltip.add((usage.priced() == usage.reported() ? "Tokens in estimate: " : "Reported tokens: ")
        + breakdown.totalTokens());
    breakdown.rows().forEach(row -> tooltip.add(row.label() + ": " + row.tokens()));
    tooltip.add("\nEstimated USD at current rates. Subscription allowances and credit "
        + "pricing may differ.");
    if (!breakdown.note().isEmpty()) {
      tooltip.add(breakdown.note());
    }
    return new ManualTestCard(breakdown.totalCost(), tooltip.toString(), goals);
  }
}
