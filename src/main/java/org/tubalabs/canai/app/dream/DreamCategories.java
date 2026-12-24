package org.tubalabs.canai.app.dream;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.memories.CategoryNames;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;

/** Rebuilt from the pinned catalog and completed pages before considering a new batch. */
final class DreamCategories {
  private final Map<String, String> primary = new HashMap<>();
  private final Map<String, String> matches = new HashMap<>();
  private final Map<String, String> purposes = new TreeMap<>();
  private final Map<String, List<String>> names = new TreeMap<>();

  DreamCategories(List<String> catalog, Map<String, List<String>> pinned,
      List<DreamFinding> prior) {
    catalog.forEach(name -> primary.put(MemoryCategoryName.key(name), name));
    pinned.forEach(this::addNames);
    for (final DreamFinding item : prior) {
      final String name = item.category();
      if (item.kind() == Kind.CATEGORY) {
        primary.put(MemoryCategoryName.key(name), name);
        purposes.put(name, DreamOverview.shorten(EvidenceText.safe(item.content()), 240));
      } else if (item.kind() == Kind.INSTRUCTIONS) {
        addNames(name, CategoryNames.alternate(item.content()));
      }
    }
  }

  private void addNames(String category, List<String> hints) {
    if (!hints.isEmpty()) {
      names.putIfAbsent(category, hints);
      for (final String hint : hints) {
        matches.merge(MemoryCategoryName.key(hint), category,
            (left, right) -> left.equals(right) ? left : "");
      }
    }
  }

  String context() {
    final StringBuilder text = new StringBuilder("\nAlternate names (data)\n");
    names.forEach((name, hints) -> text.append(name).append(" = ")
        .append(String.join(", ", hints)).append('\n'));
    text.append("Reuse earlier proposals and their purposes (data)\n");
    purposes.forEach((name, purpose) -> text.append(name).append(" = ")
        .append(purpose.replaceAll("\\s+", " ")).append('\n'));
    return text.toString();
  }

  List<DreamFinding> additions(List<DreamFinding> batch) {
    final List<DreamFinding> result = new ArrayList<>();
    for (final DreamFinding item : batch) {
      final String key = MemoryCategoryName.key(item.category());
      final String match = primary.getOrDefault(key, matches.get(key));
      if (match == null) {
        if (item.kind() == Kind.CATEGORY) {
          primary.put(key, item.category());
        }
        result.add(item);
      } else if (!match.isEmpty() && item.kind() != Kind.CATEGORY) {
        result.add(item.toBuilder().category(match).build());
      }
    }
    return result;
  }
}
