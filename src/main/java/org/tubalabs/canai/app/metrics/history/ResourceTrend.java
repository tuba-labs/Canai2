package org.tubalabs.canai.app.metrics.history;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.tubalabs.canai.app.metrics.history.ResourceReport.Point;
import org.tubalabs.canai.app.metrics.history.ResourceReport.Readings;

/** Group into UTC intervals before serialization, including only observed intervals. */
final class ResourceTrend {
  private final Map<Long, ResourceDbo> bars = new TreeMap<>();
  private final long resolution;
  private final long step;

  ResourceTrend(Resolution resolution, long duration) {
    this.resolution = resolution.millis;
    step = barWidth(duration);
  }

  private long barWidth(long duration) {
    for (final int minutes : new int[]{1, 5, 10, 15, 30, 60, 120, 360, 720, 1440, 2880}) {
      final long width = minutes * 60_000L;
      if (width >= resolution && duration <= width * 192) {
        return width;
      }
    }
    return 3 * 86_400_000L;
  }

  void add(ResourceDbo row) {
    bars.merge(row.first() / step * step, row, ResourceDbo::plus);
  }

  ResourceReport report(boolean unavailable) {
    final Optional<Readings> totals = bars.values().stream().reduce(ResourceDbo::plus)
        .map(Readings::of);
    final List<Point> points = bars.entrySet().stream()
        .map(entry -> new Point(entry.getKey(), Readings.of(entry.getValue()))).toList();
    return new ResourceReport(resolution, step, unavailable, totals, points);
  }
}
