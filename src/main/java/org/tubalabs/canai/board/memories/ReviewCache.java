package org.tubalabs.canai.board.memories;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.Getter;
import lombok.experimental.Accessors;
import org.tubalabs.canai.board.memories.MemorySuggestionService.Counts;
import org.tubalabs.canai.board.memories.MemorySuggestionService.ReviewCounts;
import org.tubalabs.canai.board.ticket.TicketId;

@Getter
@Accessors(fluent = true)
final class ReviewCache {
  private final List<MemorySuggestionDbo> all;
  private final List<MemorySuggestionDbo> pending;
  private final List<MemorySuggestionDbo> history;
  private final ReviewCounts counts;

  ReviewCache(List<MemorySuggestionDbo> suggestions) {
    all = suggestions.stream().sorted(Comparator.comparingLong(MemorySuggestionDbo::sequence)
        .thenComparing(MemorySuggestionDbo::id)).toList();
    pending = all.stream().filter(item -> item.decision().isEmpty()).toList();
    history = all.stream().filter(item -> item.decision().isPresent())
        .sorted(Comparator.comparing(item -> item.decision().orElseThrow().timestamp(),
            Comparator.reverseOrder())).toList();
    final Map<TicketId, Counts> totals = new HashMap<>();
    for (final MemorySuggestionDbo item : all) {
      item.ticket().ifPresent(ticket -> totals.merge(ticket,
          new Counts(item.decision().isPresent() ? 1 : 0, 1), Counts::plus));
    }
    counts = new ReviewCounts(pending.size(), Map.copyOf(totals));
  }

  ReviewCache with(MemorySuggestionDbo saved) {
    final List<MemorySuggestionDbo> updated = new ArrayList<>(all);
    updated.removeIf(item -> item.id().equals(saved.id()));
    updated.add(saved);
    return new ReviewCache(updated);
  }
}
