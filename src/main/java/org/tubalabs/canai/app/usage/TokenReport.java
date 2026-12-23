package org.tubalabs.canai.app.usage;

import static org.tubalabs.canai.app.usage.UsageSlices.HOUR;

import java.util.Map;
import java.util.TreeMap;

/** All boards, without ticket identities, dimensions or double counting cached input. */
public record TokenReport(Long started, boolean incomplete, long intervalMs, Counts totals,
                          Map<Long, Counts> trend) {
  public record Counts(long input, long cached, long output, long samples, long knownCache,
                       long missingTokens, long completionOnly) {
    private Counts plus(Counts other) {
      return new Counts(input + other.input, cached + other.cached, output + other.output,
          samples + other.samples, knownCache + other.knownCache,
          missingTokens + other.missingTokens, completionOnly + other.completionOnly);
    }
  }

  static final class Builder {
    private final Map<Long, Counts> trend = new TreeMap<>();
    private final long interval;
    private Counts totals = new Counts(0, 0, 0, 0, 0, 0, 0);

    Builder(long duration) {
      interval = duration > 4 * 24 * HOUR ? 24 * HOUR : HOUR;
    }

    void add(long time, UsageTotals part) {
      if (part.samples == 0 && part.missingTokens == 0) {
        return;
      }
      final Counts counts = new Counts(part.input, part.cached, part.output, part.samples,
          part.knownCache, part.missingTokens, part.completionOnly);
      totals = totals.plus(counts);
      trend.merge(time / interval * interval, counts, Counts::plus);
    }

    TokenReport build(Long started, boolean incomplete) {
      return new TokenReport(started, incomplete, interval, totals, trend);
    }
  }
}
