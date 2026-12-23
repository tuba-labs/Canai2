package org.tubalabs.canai.board.investigation;

import java.util.HashSet;
import java.util.List;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;

/** Nonempty value lists grant exactly the indicated operations. */
public record PlanScope(String objective, String consequences, int maximum,
                        List<TicketType> create, List<TicketId> targets,
                        List<TicketPriority> priorities, List<String> categories,
                        List<TicketId> dependencies) {
  public PlanScope {
    create = distinct(create);
    targets = distinct(targets);
    priorities = distinct(priorities);
    categories = distinct(categories);
    dependencies = distinct(dependencies);
    categories.forEach(MemoryCategoryName::require);
    if (objective.isBlank() || consequences.isBlank() || maximum < 1
        || create.isEmpty() && priorities.isEmpty() && categories.isEmpty()
        && dependencies.isEmpty()) {
      throw new IllegalArgumentException("Specify a bounded plan and allowed values.");
    }
  }

  private static <T> List<T> distinct(List<T> values) {
    if (new HashSet<>(values).size() != values.size()) {
      throw new IllegalArgumentException("Remove duplicate values.");
    }
    return List.copyOf(values);
  }

  public boolean edits() {
    return !priorities.isEmpty() || !categories.isEmpty() || !dependencies.isEmpty();
  }
}
