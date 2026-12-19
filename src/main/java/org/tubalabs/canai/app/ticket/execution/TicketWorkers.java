package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Key;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Kind;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;

@RequiredArgsConstructor
@Slf4j
class TicketWorkers {
  private final BoardTicketWorkflow workflow;
  private final UUID instance = UUID.randomUUID();
  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
  // The engine serializes polling and shutdown. Workers do not access this map.
  private final Map<Key, Active> running = new HashMap<>();

  boolean draining() {
    return executor.isShutdown();
  }

  long activeCount(Kind kind) {
    return running.values().stream().filter(active -> active.kind() == kind).count();
  }

  boolean isActive(Key key) {
    return running.containsKey(key);
  }

  void renewLeases() {
    running.values().removeIf(active -> active.future().isDone());
    for (final Active active : running.values()) {
      try {
        active.execution().store().leases().heartbeat(active.execution().lease());
      } catch (final TicketOptimisticLockingException e) {
        if (!active.future().isDone()) {
          active.future().cancel(true);
        }
      } catch (final RuntimeException e) {
        log.warn("Could not renew ticket lease {}", active.execution().id(), e);
      }
    }
  }

  boolean start(TicketWorkCandidate candidate) {
    try {
      final Optional<TicketLeaseDbo> lease =
          workflow.claim(candidate, instance);
      if (lease.isEmpty()) {
        return false;
      }
      final TicketExecution execution =
          new TicketExecution(candidate.board(), candidate.store(), lease.orElseThrow());
      synchronized (this) {
        if (draining()) {
          candidate.store().leases().release(lease.orElseThrow());
          return false;
        }
        running.put(candidate.key(), new Active(execution, candidate.kind(),
            executor.submit(() -> perform(execution, candidate))));
      }
      return true;
    } catch (final RuntimeException e) {
      log.warn("Could not claim ticket {}", candidate.ticket().id(), e);
      return false;
    }
  }

  private void perform(TicketExecution execution, TicketWorkCandidate candidate) {
    try {
      workflow.run(execution, candidate.ticket());
      if (!Thread.currentThread().isInterrupted()) {
        execution.store().leases().release(execution.lease());
      }
    } catch (final IOException | RuntimeException e) {
      if (!Thread.currentThread().isInterrupted()) {
        log.warn("Ticket work stopped for {} on {}", execution.id(), candidate.board().id(), e);
      }
    }
  }

  synchronized void beginDrain() {
    executor.shutdown();
  }

  void awaitIdle() throws InterruptedException {
    // Polling continues to renew leases while submitted workers finish and release them.
    if (!executor.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS)) {
      throw new IllegalStateException("Ticket workers are still active.");
    }
  }

  synchronized void stop() {
    executor.shutdownNow();
  }

  private record Active(TicketExecution execution, Kind kind, Future<?> future) {
  }
}
