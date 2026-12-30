package org.tubalabs.canai.app.ticket.execution;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.agent.AgentClient;
import org.tubalabs.canai.app.dream.DreamWorker;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.BoardTicketQueue.Recovery;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;

@Service
@EnableScheduling
@ConditionalOnProperty(name = "canai.engine.enabled", matchIfMissing = true)
@Slf4j
class BoardTicketEngine implements TicketWorkerActivity {
  private final StartupChecks startup;
  private final BoardSettingsManager settings;
  private final BoardTicketQueue queue;
  private final TicketWorkers workers;
  private final RestartAdmission admission;
  private final Optional<DreamWorker> dreams;
  private final Optional<AgentClient> service;
  private final AtomicBoolean polling = new AtomicBoolean();
  private String afterBoard = "";

  BoardTicketEngine(StartupChecks startup, BoardSettingsManager settings, BoardTicketQueue queue,
      BoardTicketWorkflow workflow, RestartAdmission admission) {
    this(startup, settings, queue, workflow, admission, Optional.empty(), Optional.empty());
  }

  BoardTicketEngine(StartupChecks startup, BoardSettingsManager settings, BoardTicketQueue queue,
      BoardTicketWorkflow workflow, RestartAdmission admission, Optional<DreamWorker> dreams,
      Optional<AgentClient> service) {
    this(startup, settings, queue, workflow, admission, dreams, service, event -> {});
  }

  @Autowired
  BoardTicketEngine(StartupChecks startup, BoardSettingsManager settings, BoardTicketQueue queue,
      BoardTicketWorkflow workflow, RestartAdmission admission, Optional<DreamWorker> dreams,
      Optional<AgentClient> service, ApplicationEventPublisher events) {
    this.service = service;
    this.dreams = dreams;
    this.startup = startup;
    this.settings = settings;
    this.queue = queue;
    this.admission = admission;
    this.workers = new TicketWorkers(workflow, admission, service, events);
  }

  @Override
  public Set<TicketId> activeTickets(String board) {
    return workers.activeTickets(board);
  }

  @Scheduled(fixedDelay = 1000)
  void poll() {
    if (polling.compareAndSet(false, true)) {
      try {
        scheduleAvailable();
      } finally {
        polling.set(false);
      }
    }
  }

  private void scheduleAvailable() {
    final Optional<Permit> reservation = admission.background();
    if (reservation.isEmpty()) {
      dreams.ifPresent(DreamWorker::yieldToTickets);
      // Continue heartbeats while the last workers finish, including cancelled futures.
      admission.read().ifPresent(permit -> {
        try (permit) {
          workers.renewLeases();
        }
      });
      return;
    }
    try (final Permit permit = reservation.orElseThrow()) {
      workers.renewLeases();
      scheduleTickets();
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not schedule ticket work", e);
    }
  }

  /** The launcher drives this pass. Scheduled polls keep heartbeats alive during preparation. */
  void prepare() throws InterruptedException {
    admission.beginPreparation();
    dreams.ifPresent(DreamWorker::yieldToTickets);
    admission.awaitPrepared();
  }

  private synchronized void scheduleTickets() throws IOException {
    final Recovery recovery = service.isPresent() && !workers.draining()
        ? queue.reconcile(service.orElseThrow(), workers) : Recovery.CLEAR;
    if (workers.draining() || recovery.waiting() || !admission.acceptingWork()
        || service.isPresent() && !service.get().canLaunch()) {
      dreams.ifPresent(DreamWorker::yieldToTickets);
      return;
    }
    final BoardSettingsDbo app = settings.loadScheduling();
    final TicketCapacity capacity = queue.capacity(app.writeParallelism().orElseThrow());
    workers.occupiedBoards().forEach(capacity::occupy);
    recovery.occupiedBoards().forEach(capacity::occupy);
    if (!capacity.available() || !startup.ready()) {
      return;
    }
    final Instant now = Instant.now();
    final List<TicketWorkCandidate> candidates = queue.scan(capacity.boards(), app, now,
        key -> workers.isActive(key) || recovery.blocked().contains(key));
    if (candidates.isEmpty() && workers.idle() && recovery.blocked().isEmpty()) {
      dreams.ifPresent(worker -> worker.idle(now));
    } else {
      dreams.ifPresent(DreamWorker::yieldToTickets);
      schedule(candidates, capacity, recovery);
    }
  }

  private void schedule(List<TicketWorkCandidate> candidates, TicketCapacity capacity,
      Recovery recovery) {
    final List<TicketWorkCandidate> waiting = new ArrayList<>(candidates);
    if (!recovery.blocked().isEmpty()) {
      waiting.removeIf(candidate -> candidate.ticket().maintenance().isPresent());
    }
    while (capacity.available() && !waiting.isEmpty()) {
      final TicketWorkCandidate candidate =
          TicketWorkOrder.next(waiting, afterBoard).orElseThrow();
      final String board = candidate.board().id();
      // Drain occupied slots once maintenance wins priority so incoming work cannot starve it.
      if (candidate.ticket().maintenance().isPresent()
          && (!workers.idle() || !capacity.available(board))) {
        return;
      }
      if (!capacity.available(board)) {
        waiting.removeIf(item -> item.board().equals(candidate.board())
            && item.ticket().maintenance().isEmpty());
        continue;
      }
      if (candidate.implementation() && capacity.singleImplementation(candidate.board())
          && implementationBusy(candidate, recovery)) {
        waiting.removeIf(item -> item.board().equals(candidate.board()) && item.implementation());
        continue;
      }
      waiting.remove(candidate);
      if (workers.start(candidate)) {
        final boolean shared = capacity.occupy(board);
        if (shared && TicketWorkOrder.rotatesAcrossBoards(candidate)) {
          afterBoard = board;
        }
      }
    }
  }

  private boolean implementationBusy(TicketWorkCandidate candidate, Recovery recovery) {
    final String board = candidate.board().id();
    try {
      if (workers.implementing(board)) {
        return true;
      }
      // After a restart an agent reservation or a local process may still own the slot.
      final Set<TicketId> occupied = new HashSet<>(
          candidate.store().leases().occupied(candidate.cutoff()));
      occupied.removeAll(workers.activeTickets(board));
      recovery.blocked().stream().filter(key -> key.boardId().equals(board))
          .forEach(key -> occupied.add(key.ticketId()));
      occupied.remove(candidate.ticket().id());
      return occupied.stream().map(candidate.store()::metadata)
          .anyMatch(TicketWorkEligibility::implementation);
    } catch (final RuntimeException e) {
      log.warn("Could not check implementation capacity for board {}", board, e);
      return true;
    }
  }

  synchronized void beginDrain() {
    dreams.ifPresent(DreamWorker::yieldToTickets);
    workers.beginDrain();
  }

  void awaitIdle() throws InterruptedException {
    workers.awaitIdle();
  }

  @PreDestroy
  synchronized void stop() {
    dreams.ifPresent(DreamWorker::yieldToTickets);
    workers.stop();
  }
}
