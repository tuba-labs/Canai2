package org.tubalabs.canai.app.ai;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessRun;

@Component
@RequiredArgsConstructor
public class HarnessRunManager {
  private final BoardSettingsManager settings;
  private final ReentrantLock lock = new ReentrantLock(true);
  private final Condition available = lock.newCondition();
  private final Set<CompletableFuture<?>> stopping = ConcurrentHashMap.newKeySet();
  private int readers;

  public HarnessRun start(Harness harness, HarnessRequest request) {
    if (request.access() != Access.READ_ONLY) {
      return harness.start(request);
    }
    acquire();
    try {
      final HarnessRun run = harness.start(request);
      // Cancellation can return before the process stops. Count it until completion.
      run.completion().whenComplete((result, failure) -> release());
      return run;
    } catch (final RuntimeException | Error e) {
      release();
      throw e;
    }
  }

  public void cancel(HarnessRun run) {
    // A timed-out caller can finish before Codex has shut down its process tree.
    final CompletableFuture<?> stopped = run.completion().toCompletableFuture();
    stopping.add(stopped);
    stopped.whenComplete((result, failure) -> stopping.remove(stopped));
    run.cancel();
  }

  public void awaitCancellations() {
    CompletableFuture.allOf(stopping.toArray(CompletableFuture<?>[]::new))
        .handle((result, failure) -> null).join();
  }

  private void acquire() {
    try {
      lock.lockInterruptibly();
      try {
        while (readers >= settings.loadScheduling().readOnlyParallelism().orElseThrow()) {
          // Recheck increases even when all current runs are still active.
          available.await(1, TimeUnit.SECONDS);
        }
        readers++;
      } finally {
        lock.unlock();
      }
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AgentException("Interrupted waiting for a read-only run.", e);
    } catch (final IOException | IllegalArgumentException e) {
      throw new AgentException("Cannot read scheduling settings.", e);
    }
  }

  private void release() {
    lock.lock();
    try {
      readers--;
      available.signal();
    } finally {
      lock.unlock();
    }
  }
}
