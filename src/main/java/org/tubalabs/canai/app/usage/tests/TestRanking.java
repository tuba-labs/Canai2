package org.tubalabs.canai.app.usage.tests;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.DoubleSummaryStatistics;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;

/** Accumulate before sorting or rounding. Only the aggregates leave the usage service. */
public final class TestRanking {
  private static final int LIMIT = 5;
  private static final Comparator<Sample> OLDEST = Comparator.comparingLong(Sample::at)
      .thenComparing(sample -> sample.run().attempt())
      .thenComparingInt(sample -> sample.run().sequence())
      .thenComparingInt(Sample::position);
  private final Map<String, PriorityQueue<Sample>> tests = new HashMap<>();
  public boolean partial;

  public void read(Path board, UUID attempt) {
    try {
      new TestTimingRepository(board).read(attempt, this);
    } catch (final IOException | RuntimeException unavailable) {
      partial = true;
    }
  }

  void include(long at, int position, MeasurementDbo measurement) {
    final PriorityQueue<Sample> latest = tests.computeIfAbsent(measurement.name(),
        ignored -> new PriorityQueue<>(LIMIT + 1, OLDEST));
    latest.add(new Sample(at, measurement.run(), position, measurement.nanos()));
    if (latest.size() > LIMIT) {
      latest.remove();
    }
  }

  private record Sample(long at, TestRunId run, int position, long nanos) {
  }

  public List<Row> rows() {
    return tests.entrySet().stream().map(entry -> {
      final DoubleSummaryStatistics times = entry.getValue().stream()
          .mapToDouble(Sample::nanos).summaryStatistics();
      return new Row(entry.getKey(), times.getCount(), times.getAverage() / 1e6,
          times.getMax() / 1e6, times.getSum() / 1e6);
    }).sorted(Comparator.comparingDouble(Row::averageMs).reversed().thenComparing(Row::name))
        .toList();
  }

  public record Row(String name, long runs, double averageMs, double maximumMs, double totalMs) {
  }
}
