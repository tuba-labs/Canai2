package org.tubalabs.canai.app.usage.tests;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.DoubleSummaryStatistics;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Accumulate before sorting or rounding. Only the aggregates leave the usage service. */
public final class TestRanking {
  private final Map<String, DoubleSummaryStatistics> tests = new HashMap<>();
  public boolean partial;

  public void read(Path board, UUID attempt, long from, long to) {
    try {
      new TestTimingRepository(board).read(attempt, from, to, this);
    } catch (final IOException | RuntimeException unavailable) {
      partial = true;
    }
  }

  void include(MeasurementDbo measurement) {
    tests.computeIfAbsent(measurement.name(), ignored -> new DoubleSummaryStatistics())
        .accept(measurement.nanos());
  }

  public List<Row> rows() {
    return tests.entrySet().stream().map(entry -> {
      final DoubleSummaryStatistics times = entry.getValue();
      return new Row(entry.getKey(), times.getCount(), times.getAverage() / 1e6,
          times.getMax() / 1e6, times.getSum() / 1e6);
    }).sorted(Comparator.comparingDouble(Row::averageMs).reversed().thenComparing(Row::name))
        .toList();
  }

  public record Row(String name, long runs, double averageMs, double maximumMs, double totalMs) {
  }
}
