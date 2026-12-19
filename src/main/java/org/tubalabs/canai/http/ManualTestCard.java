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
    final String cost = TicketCost.total(estimate.usd().orElseThrow());
    return new ManualTestCard(estimate.partial() ? cost + " partial" : cost,
        tooltip(estimate), goals);
  }

  private static String tooltip(Estimate estimate) {
    final String breakdown = String.format(Locale.ENGLISH,
        "Reported tokens: %,d\nInput: %,d\nReported cached input: %s\nOutput: %,d",
        estimate.inputTokens() + estimate.outputTokens(), estimate.inputTokens(),
        estimate.cacheReports() == 0 ? "Unknown"
            : String.format(Locale.ENGLISH, "%,d", estimate.cachedInputTokens()),
        estimate.outputTokens());
    return breakdown + "\n\nEstimated USD. Provider billing may differ."
        + (estimate.retrospective() ? "\nIncludes retrospective estimates at current rates." : "")
        + (estimate.partial() ? "\nSome attempts lack usage or rates." : "")
        + (estimate.assumedUncached() ? "\nMissing cache counts treated as uncached input." : "");
  }
}
