package org.tubalabs.canai.app.metrics.history;

import java.util.List;
import java.util.Optional;

public record ResourceReport(long resolutionMs, long barMs, boolean unavailable,
                             Optional<Readings> totals, List<Point> points) {

  public record Point(long start, Readings readings) {
  }

  public record Readings(Measure cores, Measure cpuPercent, Measure gb, Measure ramPercent,
                         Measure running, Measure occupied, Measure waiting, int saturated) {
    static Readings of(ResourceDbo row) {
      return new Readings(Measure.of(row.cores()), Measure.of(row.cpuPercent()),
          Measure.of(row.gb()), Measure.of(row.ramPercent()), Measure.of(row.running()),
          Measure.of(row.occupied()), Measure.of(row.waiting()), row.saturated());
    }
  }

  public record Measure(int count, double average, double peak) {
    static Measure of(CounterDbo counter) {
      final int count = counter.count();
      return new Measure(count, count == 0 ? 0 : counter.sum() / count, counter.peak());
    }
  }
}
