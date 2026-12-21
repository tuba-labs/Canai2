package org.tubalabs.canai.app.usage;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** A fresh accumulator per snapshot. Never combine category rows to get the overall total. */
@RequiredArgsConstructor
public final class UsageReport {
  private final Map<String, String> filters;
  private final Map<UUID, DreamUsage> dreams = new HashMap<>();
  public final UsageTotals totals = new UsageTotals();
  public final Map<String, Set<String>> choices = new LinkedHashMap<>();
  public final Map<String, Map<String, UsageTotals>> groups = new LinkedHashMap<>();
  public final Map<Long, Long> trend = new TreeMap<>();
  public final Set<Long> executions = new TreeSet<>();
  public boolean incomplete;

  boolean matches(Dimensions dimensions) {
    return dimensions.values().entrySet().stream().allMatch(entry -> {
      final String selected = filters.get(entry.getKey());
      return selected == null || selected.isEmpty() || entry.getValue().contains(selected);
    });
  }

  public List<DreamUsage> dreaming() {
    return dreams.values().stream().sorted(Comparator.comparingLong(DreamUsage::start).reversed())
        .toList();
  }

  void accept(long hour, Dimensions dimensions, UsageTotals part, Map<UUID, DreamUsage> runs) {
    final Map<String, List<String>> values = dimensions.values();
    values.forEach((name, labels) ->
        choices.computeIfAbsent(name, key -> new TreeSet<>()).addAll(labels));
    if (!matches(dimensions)) {
      return;
    }
    totals.include(part);
    runs.forEach((id, run) -> dreams.merge(id, run, DreamUsage::combine));
    if (part.attempts > 0 || part.samples > 0) {
      executions.add(hour);
    }
    if (part.samples > 0) {
      trend.merge(hour, part.input + part.output, Long::sum);
    }
    values.forEach((name, labels) -> {
      final Map<String, UsageTotals> rows = groups.computeIfAbsent(name, key -> new TreeMap<>());
      labels.forEach(label -> rows.computeIfAbsent(label, key -> new UsageTotals()).include(part));
    });
  }
}
