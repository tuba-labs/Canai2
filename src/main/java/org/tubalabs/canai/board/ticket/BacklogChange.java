package org.tubalabs.canai.board.ticket;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.tubalabs.canai.board.memories.MemoryCategoryName;

/** Only named additions and removals are permitted. Unrelated links stay intact. */
public record BacklogChange(TicketId ticket, String priority, List<String> addCategories,
                            List<String> removeCategories, List<TicketId> addDependencies,
                            List<TicketId> removeDependencies) {
  public BacklogChange {
    addCategories = List.copyOf(addCategories);
    removeCategories = List.copyOf(removeCategories);
    addDependencies = List.copyOf(addDependencies);
    removeDependencies = List.copyOf(removeDependencies);
    addCategories.forEach(MemoryCategoryName::require);
    removeCategories.forEach(MemoryCategoryName::require);
    if (!priority.isEmpty()) {
      TicketPriority.valueOf(priority);
    }
    distinct(addCategories, removeCategories);
    distinct(addDependencies, removeDependencies);
  }

  private static <T> void distinct(List<T> added, List<T> removed) {
    final List<T> all = new ArrayList<>(added);
    all.addAll(removed);
    if (new HashSet<>(all).size() != all.size()) {
      throw new IllegalArgumentException("Supply each link once.");
    }
  }

  public List<String> categories(List<String> existing) {
    return update(existing, addCategories, removeCategories);
  }

  public List<TicketId> dependencies(List<TicketId> existing) {
    return update(existing, addDependencies, removeDependencies);
  }

  private static <T> List<T> update(List<T> existing, List<T> add, List<T> remove) {
    final List<T> result = new ArrayList<>(existing);
    result.removeAll(remove);
    add.stream().filter(value -> !existing.contains(value)).forEach(result::add);
    return List.copyOf(result);
  }
}
