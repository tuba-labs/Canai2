package org.tubalabs.canai.app.metrics.history;

import java.time.Instant;
import java.time.ZoneOffset;

enum Resolution {
  MINUTE(60_000, 30 * 24 * 60),
  HOUR(3_600_000, 366 * 24);

  final long millis;
  final int slots;

  Resolution(long millis, int periods) {
    this.millis = millis;
    slots = periods + 1; // Both boundary intervals can intersect the rolling window.
  }

  long cutoff(long now) {
    return this == MINUTE ? now - 30L * 86_400_000
        : Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).minusYears(1).toInstant().toEpochMilli();
  }

  long start(long time) {
    return time - time % millis;
  }

  int slot(long time) {
    return (int) (time / millis % slots);
  }
}
