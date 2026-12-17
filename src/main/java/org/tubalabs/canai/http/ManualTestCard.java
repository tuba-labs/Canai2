package org.tubalabs.canai.http;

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
    final String tooltip = "Estimated USD at current rates. Subscription allowances and credit "
        + "pricing may differ."
        + (estimate.partial() ? " Some attempts lack usage or rates." : "")
        + (estimate.assumedUncached() ? " Missing cache counts treated as uncached input." : "");
    return new ManualTestCard(estimate.partial() ? cost + " partial" : cost, tooltip, goals);
  }
}
