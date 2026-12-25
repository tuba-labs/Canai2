package org.tubalabs.canai.http.knowledge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;

record ReadingCategory(String name, String instructions, List<MemoryDbo> entries, boolean managed) {
  static List<ReadingCategory> read(MemoryService catalog) {
    final List<CategoryInstructionsDbo> categories;
    final Set<MemoryDbo> products;
    synchronized (catalog) {
      categories = catalog.categoryInstructions(catalog.listCategories());
      products = catalog.getMemories();
    }
    return group(categories, products);
  }

  static List<ReadingCategory> group(List<CategoryInstructionsDbo> categories,
      Set<MemoryDbo> products) {
    final String fallback = "Uncategorized";
    final String fallbackKey = MemoryCategoryName.key(fallback);
    final Set<String> keys = categories.stream().map(item -> MemoryCategoryName.key(item.category()))
        .collect(Collectors.toSet());
    final Map<String, List<MemoryDbo>> grouped = products.stream()
        .sorted(Comparator.comparing(MemoryDbo::memorySummary, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(MemoryDbo::entryId))
        .collect(Collectors.groupingBy(entry -> MemoryCategoryName.assigned(entry.category())
            .map(MemoryCategoryName::key).filter(keys::contains).orElse(fallbackKey)));
    final List<ReadingCategory> sections = new ArrayList<>();
    for (final CategoryInstructionsDbo category : categories) {
      final String name = category.category();
      final String key = MemoryCategoryName.key(name);
      final List<MemoryDbo> entries = grouped.getOrDefault(key, List.of());
      sections.add(new ReadingCategory(name, category.markdown(), entries, true));
    }
    if (!keys.contains(fallbackKey) && grouped.containsKey(fallbackKey)) {
      sections.add(new ReadingCategory(fallback, "", grouped.get(fallbackKey), false));
    }
    return sections;
  }
}
