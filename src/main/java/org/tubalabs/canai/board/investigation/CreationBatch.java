package org.tubalabs.canai.board.investigation;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;

/** Proposal numbers are absolute and consecutive across all batches in an order. */
public record CreationBatch(List<Draft> tickets, String remaining, boolean complete) {
  public static final int SIZE = 25;

  public CreationBatch {
    tickets = List.copyOf(tickets);
    if (tickets.isEmpty() || tickets.size() > SIZE || remaining.length() > 2000
        || !complete && remaining.isBlank()) {
      throw new IllegalArgumentException("Provide 1–25 tickets and summarize remaining work.");
    }
  }

  public record Draft(int number, String title, String text, List<String> goals,
                      List<String> categories, List<UUID> attachmentIds, List<Integer> dependsOn) {
    Selection selection(TicketOrder order, int expected) {
      if (number != expected || goals.isEmpty()
          || new HashSet<>(dependsOn).size() != dependsOn.size()
          || dependsOn.stream().anyMatch(n -> n < 1 || n >= number)) {
        throw new IllegalArgumentException("Expected ticket " + expected
            + " with goals and distinct earlier prerequisite numbers.");
      }
      return new Selection(number, title, text, goals, categories, Set.copyOf(attachmentIds),
          dependsOn, order.ready(), order.skipDesign(), order.aiTests());
    }
  }
}
