package org.tubalabs.canai.board.investigation;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketDependencies;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.CreationPlan.Assignment;

/** The completed planning reply pins each existing prerequisite to one numbered proposal. */
public final class CreationAssignments {
  private final Map<Integer, Assignment> approved = new HashMap<>();

  public CreationAssignments(List<Assignment> assignments, int maximum) {
    for (final Assignment assignment : assignments) {
      final int number = assignment.number();
      final List<TicketId> ids = assignment.dependsOnTicketIds();
      if (number < 1 || number > maximum || ids.isEmpty()
          || new HashSet<>(ids).size() != ids.size()
          || approved.put(number, assignment) != null) {
        throw new InvestigationConflict("Assign existing prerequisites once per ticket"
            + " using numbers from 1 to " + maximum + ". Check ticket " + number + ".");
      }
    }
  }

  public void validate(TicketDependencies dependencies) {
    for (final Assignment assignment : approved.values()) {
      validate(dependencies, assignment.dependsOnTicketIds());
    }
  }

  public static void validate(TicketDependencies dependencies, List<TicketId> links) {
    try {
      dependencies.validateNew(links);
    } catch (final IllegalArgumentException invalid) {
      throw new InvestigationConflict(invalid.getMessage(), invalid);
    }
  }

  void check(Selection edit) {
    final Assignment target = approved.get(edit.number());
    final List<TicketId> expected = target == null ? List.of() : target.dependsOnTicketIds();
    if (target != null && !target.title().equals(edit.title())
        || expected.size() != edit.dependsOnTicketIds().size()
        || !new HashSet<>(edit.dependsOnTicketIds()).containsAll(expected)) {
      throw new InvestigationConflict("Use the approved title and existing prerequisites for"
          + " ticket " + edit.number() + ". Expected dependsOnTicketIds " + expected + ".");
    }
  }

  void coverage(int count, boolean complete) {
    if (complete && approved.keySet().stream().anyMatch(number -> number > count)) {
      throw new InvestigationConflict("Finish all approved prerequisite assignments before"
          + " marking the order complete.");
    }
  }
}
