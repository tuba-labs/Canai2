package org.tubalabs.canai.app.metrics.history;

/** A zero count is unavailable, even when the sum and maximum are both zero. */
record CounterDbo(int count, double sum, double peak) {
  static final CounterDbo MISSING = new CounterDbo(0, 0, 0);

  static CounterDbo of(double value) {
    return new CounterDbo(1, value, value);
  }

  CounterDbo plus(CounterDbo other) {
    return new CounterDbo(count + other.count, sum + other.sum, Math.max(peak, other.peak));
  }
}
