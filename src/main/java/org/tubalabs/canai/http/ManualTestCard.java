package org.tubalabs.canai.http;

import java.util.Locale;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.board.data.TicketCostEstimator.Estimate;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.testablegoal.ManualTestResults;

record ManualTestCard(String cost, String tooltip, ManualTestResults goals) {
  static ManualTestCard read(TicketGitRepoStorage store, TicketMetadata ticket,
      TicketCostEstimator estimator) {
    final ManualTestResults goals = ManualTestResults.read(store, ticket);
    final Estimate estimate = estimator.estimate(store.prompts().history(ticket.id()));
    if (estimate.usd().isEmpty()) {
      return new ManualTestCard("—", "No token usage with known rates.", goals);
    }
    final String cost = "$" + estimate.usd().orElseThrow().toPlainString();
    return new ManualTestCard(estimate.partial() ? cost + " partial" : cost,
        tooltip(estimate), goals);
  }

  private static String tooltip(Estimate estimate) {
    final String breakdown = String.format(Locale.ENGLISH,
        "Tokens in estimate: %,d\nUncached input: %,d\nCached input: %,d\nOutput: %,d",
        estimate.inputTokens() + estimate.outputTokens(),
        estimate.inputTokens() - estimate.cachedInputTokens(),
        estimate.cachedInputTokens(), estimate.outputTokens());
    return breakdown + "\n\nEstimated USD at current rates. Subscription allowances and credit "
        + "pricing may differ."
        + (estimate.partial() ? "\nSome attempts lack usage or rates." : "")
        + (estimate.assumedUncached() ? "\nMissing cache counts treated as uncached input." : "");
  }
}
