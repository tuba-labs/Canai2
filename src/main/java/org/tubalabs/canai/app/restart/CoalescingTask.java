package org.tubalabs.canai.app.restart;

import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;

/** Coalesce signals during a pass. Each follow-up must cross the handover gate again. */
@Slf4j
@RequiredArgsConstructor
public final class CoalescingTask {
  private final Supplier<Optional<Permit>> admission;
  private final Executor executor;
  private final Runnable action;
  private boolean running;
  private boolean requested;

  public synchronized void request() {
    if (running) {
      requested = true;
    } else {
      admission.get().ifPresent(this::start);
    }
  }

  private void start(Permit permit) {
    running = true;
    try {
      executor.execute(() -> run(permit));
    } catch (final RuntimeException failure) {
      running = false;
      permit.close();
      log.warn("Could not schedule work. The next poll will retry.", failure);
    } catch (final Error failure) {
      running = false;
      permit.close();
      throw failure;
    }
  }

  private void run(Permit permit) {
    try (permit) {
      synchronized (this) {
        // Signals received before this pass starts are already covered by its snapshot.
        requested = false;
      }
      try {
        action.run();
      } finally {
        finished();
      }
    }
  }

  private synchronized void finished() {
    running = false;
    if (requested) {
      requested = false;
      request();
    }
  }
}
