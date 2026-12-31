package org.tubalabs.canai.board.ticket.combine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.tubalabs.canai.board.ticket.TicketId;

final class MergeOrder {
  private MergeOrder() {
  }

  // Among currently runnable items, always take the first one on the board.
  static List<MergeSource> initial(List<MergeSource> displayed) {
    final Map<TicketId, MergeSource> pending = index(displayed);
    final List<MergeSource> ordered = new ArrayList<>();
    while (!pending.isEmpty()) {
      final MergeSource next = pending.values().stream()
          .filter(item -> item.prerequisites().stream().noneMatch(pending::containsKey))
          .findFirst().orElseThrow(() -> new IllegalArgumentException(
              "Dependency cycle among selected tickets. Fix the prerequisites first."));
      ordered.add(pending.remove(next.id()));
    }
    return List.copyOf(ordered);
  }

  static List<MergeSource> validate(List<MergeSource> sources, List<TicketId> order) {
    final Map<TicketId, MergeSource> pending = index(sources);
    final List<MergeSource> result = new ArrayList<>();
    for (final TicketId id : order) {
      final MergeSource item = pending.remove(id);
      if (item == null || item.prerequisites().stream().anyMatch(pending::containsKey)) {
        throw new IllegalArgumentException("Keep each ticket after its prerequisites.");
      }
      result.add(item);
    }
    if (!pending.isEmpty()) {
      throw new IllegalArgumentException("Include every reviewed ticket exactly once.");
    }
    return List.copyOf(result);
  }

  private static Map<TicketId, MergeSource> index(List<MergeSource> sources) {
    final Map<TicketId, MergeSource> pending = new LinkedHashMap<>();
    sources.forEach(item -> pending.put(item.id(), item));
    if (pending.size() < 2 || pending.size() != sources.size()) {
      throw new IllegalArgumentException("Select at least two distinct Implementation tickets.");
    }
    return pending;
  }
}
