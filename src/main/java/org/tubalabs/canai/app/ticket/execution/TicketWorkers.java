package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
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
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;

@RequiredArgsConstructor
@Slf4j
class TicketWorkers {
  private final BoardTicketWorkflow workflow;
  private final RestartAdmission admission;
  private final Optional<AgentClient> service;

  // Covers actual worker lifetimes, including canceled tasks still unwinding.
  private int admitted;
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
    return admitted == 0;
  }

  int activeCount() {
    return running.size();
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

  synchronized boolean start(TicketWorkCandidate candidate) {
    final boolean maintenance = candidate.ticket().maintenance().isPresent();
    return start(candidate, maintenance, Optional.empty());
  }

  synchronized boolean recover(TicketWorkCandidate candidate, TicketLeaseDbo lease) {
    return start(candidate, candidate.ticket().maintenance().isPresent(), Optional.of(lease));
  }

  private boolean start(TicketWorkCandidate candidate, boolean maintenance,
      Optional<TicketLeaseDbo> previous) {
    if (exclusive || maintenance && admitted > 0 || isActive(candidate.key())) {
      return false;
    }
    final Optional<Permit> reservation = previous.isPresent()
        ? admission.recovery() : admission.worker();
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
          task.run();
        } finally {
          finished();
        }
      });
      admitted++;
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

  private synchronized void finished() {
    admitted--;
    exclusive = false;
  }

  private void perform(TicketExecution execution, TicketWorkCandidate candidate) {
    try {
      if (execution.lease().agent().isPresent()) {
        workflow.recover(execution, candidate.ticket());
      } else {
        workflow.run(execution, candidate.ticket());
      }
      if (!Thread.currentThread().isInterrupted()) {
        execution.store().leases().release(execution.lease());
      }
    } catch (final RunDetached detached) {
      // The next owner adopts the reservation, even after the ordinary lease timeout.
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

  private record Active(TicketExecution execution, Future<?> future) {
  }
}
