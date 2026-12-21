package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.agent.AgentClient;
import org.tubalabs.canai.app.agent.RunDetached;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Key;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;

@RequiredArgsConstructor
@Slf4j
class TicketWorkers {
  private final BoardTicketWorkflow workflow;
  private final RestartAdmission admission;
  private final Optional<AgentClient> service;
  private long completions;
  private volatile RestartQueue restart;
  private boolean exclusive;
  private final UUID instance = UUID.randomUUID();
  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
  // A board snapshot must not span removal of a finished worker and admission of its successor.
  private final Map<Key, Active> running = Collections.synchronizedMap(new HashMap<>());

  TicketWorkers(BoardTicketWorkflow workflow, RestartAdmission admission) {
    this(workflow, admission, Optional.empty());
  }

  Set<TicketId> activeTickets(String board) {
    final Set<TicketId> tickets = new HashSet<>();
    running.forEach((key, active) -> {
      if (key.boardId().equals(board) && !active.future().isDone()) {
        tickets.add(key.ticketId());
      }
    });
    return Set.copyOf(tickets);
  }

  boolean draining() {
    return executor.isShutdown();
  }

  synchronized boolean idle() {
    return running.isEmpty();
  }

  int activeCount() {
    return running.size();
  }

  boolean isActive(Key key) {
    return running.containsKey(key);
  }

  void renewLeases() {
    for (final Active active : List.copyOf(running.values())) {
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
    return start(candidate, Optional.empty());
  }

  synchronized boolean start(TicketWorkCandidate candidate, Optional<RestartQueue> queue) {
    return start(candidate, queue, Optional.empty());
  }

  synchronized boolean recover(TicketWorkCandidate candidate, TicketLeaseDbo lease) {
    return start(candidate, Optional.empty(), Optional.of(lease));
  }

  private boolean start(TicketWorkCandidate candidate, Optional<RestartQueue> queue,
      Optional<TicketLeaseDbo> previous) {
    final boolean maintenance = candidate.ticket().maintenance().isPresent();
    if (exclusive || maintenance && !running.isEmpty() || isActive(candidate.key())) {
      return false;
    }
    final Optional<Permit> reservation;
    if (previous.isPresent()) {
      reservation = admission.recovery();
    } else {
      reservation = queue.isPresent() ? admission.queuedWorker() : admission.worker();
    }
    if (reservation.isEmpty()) {
      return false;
    }
    final Permit permit = reservation.orElseThrow();
    boolean submitted = false;
    try {
      final Optional<TicketLeaseDbo> lease = previous.isPresent()
          ? previous.map(old -> candidate.store().leases().adopt(old, instance))
          : workflow.claim(candidate, instance);
      if (lease.isEmpty()) {
        return false;
      }
      final TicketExecution execution =
          new TicketExecution(candidate.board(), candidate.store(), lease.orElseThrow(), service,
              Optional.empty());
      if (draining()) {
        candidate.store().leases().release(lease.orElseThrow());
        return false;
      }
      final FutureTask<Void> task = new FutureTask<>(() -> perform(execution, candidate), null);
      // Cancellation can mark a Future done before run starts or while it is still unwinding.
      executor.execute(() -> {
        try (permit) {
          try {
            task.run();
          } finally {
            finished(candidate.key());
          }
        }
      });
      queue.ifPresent(work -> work.started(candidate));
      exclusive = maintenance;
      submitted = true;
      running.put(candidate.key(), new Active(execution, task));
      return true;
    } catch (final RuntimeException e) {
      log.warn("Could not claim ticket {}", candidate.ticket().id(), e);
      return false;
    } finally {
      if (!submitted) {
        permit.close();
      }
    }
  }

  private synchronized void finished(Key key) {
    running.remove(key);
    exclusive = false;
    completions++;
    notifyAll();
  }

  synchronized RestartQueue beginPreparation() {
    restart = new RestartQueue(admission.beginPreparation());
    return restart;
  }

  void endPreparation() {
    restart = null;
  }

  synchronized boolean participating(RestartQueue queue) {
    return running.keySet().stream().anyMatch(key -> queue.includes(key.boardId()))
        || queue.hasQueue();
  }

  synchronized long completions() {
    return completions;
  }

  /** A worker may have finished during the scan, including the last worker in a full pool. */
  synchronized boolean awaitChange(long before) throws InterruptedException {
    if (before == completions && !running.isEmpty()) {
      wait(1000);
    }
    return before != completions || !running.isEmpty();
  }

  private void perform(TicketExecution execution, TicketWorkCandidate candidate) {
    try {
      if (execution.lease().agent().isPresent()) {
        workflow.recover(execution, candidate.ticket());
      } else {
        runClaimed(execution, candidate);
      }
      if (!Thread.currentThread().isInterrupted()) {
        release(execution, candidate);
      }
    } catch (final RunDetached detached) {
      // The next owner adopts the reservation, even after the ordinary lease timeout.
    } catch (final IOException | RuntimeException e) {
      if (!Thread.currentThread().isInterrupted()) {
        log.warn("Ticket work stopped for {} on {}", execution.id(), candidate.board().id(), e);
      }
    }
  }

  private void runClaimed(TicketExecution execution, TicketWorkCandidate candidate)
      throws IOException {
    TicketExecution.checkInterrupted();
    execution.timer().scheduled();
    final boolean queued = candidate.ticket().ready();
    if (queued) {
      execution.owned(() -> {
        final TicketDbo ticket = execution.ticket();
        if (ticket.version() == candidate.ticket().version()) {
          execution.store().timeLog().record(ticket, Phase.WORKING,
              execution.lease().heartbeat().atOffset(ZoneOffset.UTC));
        }
        return null;
      });
    }
    try {
      workflow.run(execution, candidate.ticket());
    } finally {
      final String step = candidate.repair() ? "REPAIR" : candidate.ticket().ticketSubState()
          .orElseGet(() -> TicketWorkEligibility.initialStep(candidate.ticket())).name();
      execution.preparation().partial(execution, step);
      if (queued && !Thread.currentThread().isInterrupted()) {
        execution.owned(() -> {
          final TicketDbo ticket = execution.ticket();
          if (ticket.version() == candidate.ticket().version() && ticket.ready()) {
            execution.store().timeLog().record(ticket, Phase.QUEUED);
          }
          return null;
        });
      }
    }
  }

  /** Capture and release under one lock so a simultaneous cutoff cannot miss a continuation. */
  private void release(TicketExecution execution, TicketWorkCandidate candidate) {
    execution.store().readConsistently(execution.id(), () -> {
      final RestartQueue queue = restart;
      try {
        if (queue != null) {
          execution.store().leases().check(execution.lease());
          queue.completed(candidate);
        }
      } finally {
        execution.store().leases().release(execution.lease());
      }
      return null;
    });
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

  private record Active(TicketExecution execution, Future<?> future) {
  }
}
