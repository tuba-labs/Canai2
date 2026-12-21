package org.tubalabs.canai.http.preparation;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.tubalabs.canai.integration.ai.preparation.Preparation;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;

record PreparationBenchmarks(String group, List<Row> rows) {
  record Row(String phase, int samples, String median, String p95) {
  }

  static List<PreparationBenchmarks> summarize(List<Preparation> timings) {
    return timings.stream().collect(Collectors.groupingBy(PreparationView::group, TreeMap::new,
        Collectors.toList())).entrySet().stream()
        .map(group -> new PreparationBenchmarks(group.getKey(), rows(group.getValue()))).toList();
  }

  private static List<Row> rows(List<Preparation> group) {
    return Arrays.stream(Phase.values())
        .filter(phase -> group.stream().anyMatch(timing -> PreparationView.visible(phase, timing)))
        .map(phase -> distribution(phase, group)).toList();
  }

  private static Row distribution(Phase phase, List<Preparation> group) {
    final long[] values = group.stream().map(timing -> timing.milliseconds().get(phase))
        .filter(Objects::nonNull).mapToLong(Long::longValue).sorted().toArray();
    final int count = values.length;
    if (count == 0) {
      return new Row(PreparationView.label(phase), 0, "Unavailable", "Unavailable");
    }
    final BigDecimal median = BigDecimal.valueOf(values[(count - 1) / 2])
        .add(BigDecimal.valueOf(values[count / 2])).divide(BigDecimal.TWO);
    return new Row(PreparationView.label(phase), count, median.toPlainString(),
        Long.toString(values[count - 1 - count / 20]));
  }
}
