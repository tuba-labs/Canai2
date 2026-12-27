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
    final int slots = app.writeParallelism().orElseThrow() - workers.activeCount()
        - recovery.occupied();
    if (slots <= 0 || !startup.ready()) {
      return;
    }
    final Instant now = Instant.now();
    final List<TicketWorkCandidate> candidates = queue.scan(app, now,
        key -> workers.isActive(key) || recovery.blocked().contains(key));
    if (candidates.isEmpty() && workers.idle() && recovery.blocked().isEmpty()) {
      dreams.ifPresent(worker -> worker.idle(now));
    } else {
      dreams.ifPresent(DreamWorker::yieldToTickets);
      schedule(candidates, slots, recovery);
    }
  }

  private void schedule(List<TicketWorkCandidate> candidates, int slots, Recovery recovery) {
    final List<TicketWorkCandidate> waiting = new ArrayList<>(candidates);
    if (!recovery.blocked().isEmpty()) {
      waiting.removeIf(candidate -> candidate.ticket().maintenance().isPresent());
    }
    while (slots > 0 && !waiting.isEmpty()) {
      final TicketWorkCandidate candidate =
          TicketWorkOrder.next(waiting, afterBoard).orElseThrow();
      // Drain occupied slots once maintenance wins priority so incoming work cannot starve it.
      if (candidate.ticket().maintenance().isPresent() && workers.activeCount() > 0) {
        return;
      }
      if (candidate.implementation() && implementationBusy(candidate, recovery)) {
        waiting.removeIf(item -> item.board().equals(candidate.board()) && item.implementation());
        continue;
      }
      waiting.remove(candidate);
      if (workers.start(candidate)) {
        slots--;
        if (TicketWorkOrder.rotatesAcrossBoards(candidate)) {
          afterBoard = candidate.board().id();
        }
      }
    }
  }

  private boolean implementationBusy(TicketWorkCandidate candidate, Recovery recovery) {
    final String board = candidate.board().id();
    try {
      if (!settings.singleImplementation(candidate.board())) {
        return false;
      }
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
    } catch (final IOException | RuntimeException e) {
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
