package org.tubalabs.canai.http.mcp;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.http.mcp.AgentBoardMBean.Execution;

/** Wait on the agent side, outside the board's write permits, until the exchange reattaches. */
@RequiredArgsConstructor
final class ManagedTestingCalls {
  static final Duration HANDOVER = Duration.ofMinutes(10);
  private static final long HANDOVER_NANOS = HANDOVER.toNanos();
  private final Supplier<Optional<? extends AgentBoardMBean>> owner;
  private final LongSupplier nanoTime;
  private final Pause pause;

  ManagedTestingCalls(Supplier<Optional<? extends AgentBoardMBean>> owner) {
    this(owner, System::nanoTime, Thread::sleep);
  }

  String invoke(Execution call, Run run) {
    final String request = AgentJson.encode(call);
    final long start = nanoTime.getAsLong();
    long delayMillis = 100;
    while (!Thread.currentThread().isInterrupted()) {
      if (!run.available()) {
        return "RUN_CLOSED";
      }
      if (nanoTime.getAsLong() - start >= HANDOVER_NANOS) {
        break;
      }
      final Optional<? extends AgentBoardMBean> current = owner.get();
      if (current.isPresent()) {
        // The remote readiness check may have outlived the run or the handover budget.
        if (!run.available()) {
          return "RUN_CLOSED";
        }
        if (Thread.currentThread().isInterrupted()
            || nanoTime.getAsLong() - start >= HANDOVER_NANOS) {
          break;
        }
        try {
          final String result = current.orElseThrow().execute(request);
          if (!result.isEmpty()) {
            return result;
          }
        } catch (final RuntimeException disconnected) {
          // An owner change can lose a successful reply. Let refresh_testing reconcile it.
          return "UNAVAILABLE";
        }
      }
      try {
        final long remaining = HANDOVER_NANOS - (nanoTime.getAsLong() - start);
        if (remaining < TimeUnit.MILLISECONDS.toNanos(1)) {
          break;
        }
        pause.sleep(Math.min(delayMillis, TimeUnit.NANOSECONDS.toMillis(remaining)));
        delayMillis = Math.min(1000, 2 * delayMillis);
      } catch (final InterruptedException interrupted) {
        Thread.currentThread().interrupt();
        break;
      }
    }
    return "UNAVAILABLE";
  }

  @FunctionalInterface
  interface Pause {
    void sleep(long millis) throws InterruptedException;
  }
}
