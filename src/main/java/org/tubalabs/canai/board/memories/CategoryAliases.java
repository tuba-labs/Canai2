package org.tubalabs.canai.board.memories;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.tubalabs.canai.board.knowledge.LessonDbo;

/** Immutable, flattened lookup for one catalog generation. Keys use board normalization. */
public record CategoryAliases(Map<String, String> targets) {
  public static final CategoryAliases NONE = new CategoryAliases(Map.of());

  public CategoryAliases {
    targets = Map.copyOf(targets);
  }

  static CategoryAliases resolve(Map<String, String> edges) {
    final Map<String, String> names = new HashMap<>();
    for (final String key : edges.keySet()) {
      String name = edges.get(key);
      for (int depth = 0; edges.containsKey(MemoryCategoryName.key(name)); depth++) {
        if (depth >= edges.size()) {
          throw new IllegalArgumentException("Circular category aliases.");
        }
        name = edges.get(MemoryCategoryName.key(name));
      }
      names.put(key, name);
      names.put(MemoryCategoryName.key(name), name);
    }
    return new CategoryAliases(names);
  }

  public String canonical(String name) {
    return targets.isEmpty() ? name : targets.getOrDefault(MemoryCategoryName.key(name), name);
  }

  public List<String> selection(List<String> names) {
    return names.stream().map(this::canonical).distinct().toList();
  }

  MemoryDbo product(MemoryDbo product) {
    final List<String> names = product.category().stream().map(this::canonical).toList();
    return names.equals(product.category()) ? product : product.toBuilder().category(names).build();
  }

  LessonDbo lesson(LessonDbo lesson) {
    final List<String> names = lesson.categories().stream().map(this::canonical).toList();
    return names.equals(lesson.categories()) ? lesson
        : lesson.toBuilder().categories(names).build();
  }
}
