package org.tubalabs.canai.app.ai;

import java.time.Clock;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.RunCounters;

/** Track running agents across boards and forward cumulative usage to each run. */
@Component
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
@Slf4j
public final class HarnessActivity {
  private final Clock clock;
  private final AtomicInteger running = new AtomicInteger();

  HarnessActivity() {
    this(Clock.systemUTC());
  }

  void observe(HarnessRun run) {
    observe(run, new RunCounters());
  }

  void observe(HarnessRun run, RunCounters counters) {
    running.incrementAndGet();
    try {
      run.onUsage(total -> {
        try {
          counters.sample(clock.millis(), total);
        } catch (final RuntimeException unavailable) {
          log.debug("Usage timestamp unavailable.");
        }
      });
    } catch (final RuntimeException e) {
      log.debug("Incremental token reports unavailable", e);
    }
    run.completion().whenComplete((result, failure) -> running.decrementAndGet());
  }

  public int running() {
    return running.get();
  }
}
