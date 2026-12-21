package org.tubalabs.canai.app.usage;

import static org.tubalabs.canai.app.usage.UsageDbo.Kind.MERGE;
import static org.tubalabs.canai.app.usage.UsageDbo.Kind.WORKER;

import java.util.HashMap;
import java.util.Map;
import org.tubalabs.canai.integration.ai.RunUsage.Sample;

/** Half-open ranges. Attempts and runtime land at completion, tokens at measurement time. */
final class UsageSlices {
  static final long HOUR = 3_600_000L;

  private UsageSlices() {
  }

  static long hour(long time) {
    return Math.floorDiv(time, HOUR) * HOUR;
  }

  static Map<Long, UsageTotals> split(UsageDbo item, long from, long to) {
    final Map<Long, UsageTotals> hours = new HashMap<>();
    if (item.kind() == WORKER || item.kind() == MERGE) {
      final long end = Math.min(item.end(), to);
      for (long time = Math.max(item.start(), from); time < end; ) {
        final long next = Math.min(hour(time) + HOUR, end);
        final UsageTotals totals = new UsageTotals();
        if (item.kind() == WORKER) {
          totals.worker.put(item.ticket(), next - time);
        } else {
          totals.merge = next - time;
          totals.merges++;
        }
        hours.put(hour(time), totals);
        time = next;
      }
      return hours;
    }
    if (item.end() >= from && item.end() < to) {
      hours.computeIfAbsent(hour(item.end()), key -> new UsageTotals()).complete(item);
    }
    for (final Sample sample : item.usage().samples()) {
      if (sample.at() >= from && sample.at() < to) {
        hours.computeIfAbsent(hour(sample.at()), key -> new UsageTotals())
            .tokens(sample.tokens(), item.rates(), item.incremental());
      }
    }
    return hours;
  }
}
