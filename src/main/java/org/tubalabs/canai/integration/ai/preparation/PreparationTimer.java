package org.tubalabs.canai.integration.ai.preparation;

import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Mode;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;

/** Owned by one worker. Classification and the main operation share a pickup instant. */
public final class PreparationTimer {
  private final LongSupplier ticker;
  private final long origin;
  private final Instant started;
  private final Map<Phase, Long> times = new EnumMap<>(Phase.class);
  @Getter
  @Setter
  @Accessors(fluent = true)
  private Mode mode = Mode.OTHER;
  private Instant invoked;

  public PreparationTimer() {
    this(System::nanoTime, Instant.now());
  }

  public PreparationTimer(LongSupplier ticker, Instant started) {
    this(ticker, started, ticker.getAsLong());
  }

  private PreparationTimer(LongSupplier ticker, Instant started, long origin) {
    this.ticker = ticker;
    this.started = started;
    this.origin = origin;
  }

  public PreparationTimer classification() {
    return new PreparationTimer(ticker, started, origin).mode(mode);
  }

  public void classified(PreparationTimer classifier) {
    if (classifier.invoked != null) {
      times.put(Phase.FIRST_INVOCATION, classifier.times.get(Phase.INVOCATION));
    }
  }

  public void scheduled() {
    times.put(Phase.SCHEDULING, elapsed(origin) - times.getOrDefault(Phase.MESSAGE, 0L));
  }

  public Span measure(Phase phase) {
    final long start = ticker.getAsLong();
    return () -> times.merge(phase, elapsed(start), Long::sum);
  }

  private long elapsed(long start) {
    return TimeUnit.NANOSECONDS.toMillis(ticker.getAsLong() - start);
  }

  public HarnessRun launch(Harness harness, HarnessRequest request) {
    invoked = Instant.now();
    final long elapsed = elapsed(origin);
    times.put(Phase.INVOCATION, elapsed);
    times.putIfAbsent(Phase.FIRST_INVOCATION, elapsed);
    try (final Span ignored = measure(Phase.LAUNCH)) {
      return harness.start(request);
    }
  }

  public Optional<HarnessStartup> startup(Optional<Instant> firstRequest) {
    return Optional.ofNullable(invoked).map(at ->
        new HarnessStartup(at, times.get(Phase.LAUNCH), firstRequest));
  }

  public Preparation snapshot(String operation, Optional<Instant> firstRequest) {
    final Preparation base = new Preparation(started, operation, mode, times);
    return startup(firstRequest).map(value -> value.apply(base)).orElse(base);
  }

  public interface Span extends AutoCloseable {
    @Override
    void close();
  }
}
