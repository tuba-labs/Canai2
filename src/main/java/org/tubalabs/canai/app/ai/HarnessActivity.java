package org.tubalabs.canai.app.ai;

import java.time.Clock;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.RunCounters;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Shared across boards. Only the per-run listener needs to remember a cumulative counter. */
@Component
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
@Slf4j
public final class HarnessActivity {
  private final Clock clock;
  private final AtomicInteger running = new AtomicInteger();
  private final NavigableMap<Long, TokenUsage> reports = new TreeMap<>();

  HarnessActivity() {
    this(Clock.systemUTC());
  }

  void observe(HarnessRun run) {
    observe(run, new RunCounters());
  }

  void observe(HarnessRun run, RunCounters counters) {
    final RunTokenReports listener = new RunTokenReports(this::record);
    running.incrementAndGet();
    try {
      run.onUsage(total -> {
        listener.accept(total);
        try {
          counters.sample(clock.millis(), total);
        } catch (final RuntimeException unavailable) {
          log.debug("Usage timestamp unavailable.");
        }
      });
    } catch (final RuntimeException e) {
      log.debug("Incremental token reports unavailable", e);
    }
    run.completion().whenComplete((result, failure) -> {
      running.decrementAndGet();
      if (result != null) {
        result.usage().ifPresent(listener);
      }
    });
  }

  public int running() {
    return running.get();
  }

  private synchronized void record(TokenUsage delta) {
    final long now = clock.millis();
    expire(now);
    reports.merge(now, delta, HarnessActivity::sum);
  }

  public synchronized Optional<TokenUsage> lastMinute(long now) {
    expire(now);
    return reports.headMap(now, true).values().stream().reduce(HarnessActivity::sum);
  }

  private void expire(long now) {
    reports.headMap(now - 60_000, true).clear();
  }

  private static TokenUsage sum(TokenUsage a, TokenUsage b) {
    final boolean known = a.cachedInputTokens().isPresent() && b.cachedInputTokens().isPresent();
    final OptionalLong cached = known
        ? OptionalLong.of(a.cachedInputTokens().getAsLong() + b.cachedInputTokens().getAsLong())
        : OptionalLong.empty();
    return new TokenUsage(a.inputTokens() + b.inputTokens(), cached,
        a.outputTokens() + b.outputTokens());
  }
}
