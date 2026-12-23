package org.tubalabs.canai.http;

import java.util.StringJoiner;
import org.tubalabs.canai.app.board.data.TicketUsage;

record BoardCost(String amount, String tooltip) {
  static BoardCost from(TicketUsage usage) {
    if (usage.tokens().isEmpty()) {
      return new BoardCost("—", "No token usage with known rates.");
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
    return new BoardCost(breakdown.totalCost(), tooltip.toString());
  }
}
