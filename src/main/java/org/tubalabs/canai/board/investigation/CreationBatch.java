package org.tubalabs.canai.board.investigation;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.TicketWork;
import org.tubalabs.canai.board.ticket.subtask.SubtaskList;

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
                      List<String> categories, List<UUID> attachmentIds, List<Integer> dependsOn,
                      TicketWork work, List<TicketId> dependsOnTicketIds,
                      Map<String, String> templateValues) {
    public Draft {
      templateValues = Map.copyOf(templateValues);
      dependsOnTicketIds = List.copyOf(dependsOnTicketIds);
    }

    public Draft(int number, String title, String text, List<String> goals, List<String> categories,
        List<UUID> attachmentIds, List<Integer> dependsOn, TicketWork work,
        List<TicketId> dependsOnTicketIds) {
      this(number, title, text, goals, categories, attachmentIds, dependsOn, work,
          dependsOnTicketIds, Map.of());
    }

    public Draft(int number, String title, String text, List<String> goals, List<String> categories,
        List<UUID> attachmentIds, List<Integer> dependsOn) {
      this(number, title, text, goals, categories, attachmentIds, dependsOn, null, List.of());
    }

    Selection selection(TicketOrder order, int expected) {
      final DraftRequirements requirements = new DraftRequirements(order.template(),
          templateValues);
      final List<String> merged = requirements.goals(goals);
      if (number != expected || merged.isEmpty()
          || new HashSet<>(dependsOn).size() != dependsOn.size()
          || dependsOn.stream().anyMatch(n -> n < 1 || n >= number)) {
        throw new IllegalArgumentException("Expected ticket " + expected
            + " with goals and distinct earlier prerequisite numbers.");
      }
      final TicketWork resolved = requirements.work(work == null ? TicketWork.IMPLEMENTATION : work);
      final String heading = requirements.title(title);
      final String description = resolved.type() == TicketType.SEQUENTIAL
          ? requirements.text(heading, SubtaskList.parse(text)) : requirements.text(heading, text);
      return new Selection(number, heading, description, merged,
          requirements.categories(categories), Set.copyOf(attachmentIds), dependsOn,
          order.ready() && resolved.type() != TicketType.YOLO, order.skipDesign(), order.aiTests(),
          work == null && order.template() == null ? null : resolved, dependsOnTicketIds,
          templateValues);
    }
  }
}
