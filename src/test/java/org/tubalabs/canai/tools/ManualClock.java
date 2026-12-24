package org.tubalabs.canai.tools;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

public final class ManualClock extends Clock {
  private final AtomicReference<Instant> time;
  private final ZoneId zone;

  public ManualClock(Instant start) {
    this(new AtomicReference<>(start), ZoneOffset.UTC);
  }

  private ManualClock(AtomicReference<Instant> time, ZoneId zone) {
    this.time = time;
    this.zone = zone;
  }

  public Instant advance(Duration elapsed) {
    if (elapsed.isNegative()) {
      throw new IllegalArgumentException("Cannot advance by a negative duration.");
    }
    return time.updateAndGet(now -> now.plus(elapsed));
  }

  @Override
  public ZoneId getZone() {
    return zone;
  }

  @Override
  public Clock withZone(ZoneId zone) {
    return new ManualClock(time, zone);
  }

  @Override
  public Instant instant() {
    return time.get();
  }
}
