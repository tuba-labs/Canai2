package org.tubalabs.canai.http.knowledge;

import java.util.ArrayList;
import java.util.List;

record CategoryCounts(String value, String name, int facts, int references) {
  static List<CategoryCounts> forReader(List<ReadingCategory> sections, int factLimit) {
    final List<CategoryCounts> rows = new ArrayList<>();
    for (final ReadingCategory section : sections) {
      final int facts = (int) section.entries().stream()
          .filter(entry -> entry.fitsFact(factLimit)).count();
      rows.add(new CategoryCounts(Integer.toString(rows.size()), section.name(), facts,
          section.entries().size() - facts));
    }
    rows.addFirst(new CategoryCounts("", "All categories",
        rows.stream().mapToInt(CategoryCounts::facts).sum(),
        rows.stream().mapToInt(CategoryCounts::references).sum()));
    return rows;
  }

  int total() {
    return facts + references;
  }
}
