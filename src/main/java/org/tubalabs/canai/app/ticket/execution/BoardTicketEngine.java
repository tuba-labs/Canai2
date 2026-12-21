package org.tubalabs.canai.app.ticket.execution;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.agent.AgentClient;
import org.tubalabs.canai.app.dream.DreamWorker;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.startup.StartupChecks;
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

  @Autowired
  BoardTicketEngine(StartupChecks startup, BoardSettingsManager settings, BoardTicketQueue queue,
      BoardTicketWorkflow workflow, RestartAdmission admission, Optional<DreamWorker> dreams,
      Optional<AgentClient> service) {
    this.service = service;
    this.dreams = dreams;
    this.startup = startup;
    this.settings = settings;
    this.queue = queue;
    this.admission = admission;
    this.workers = new TicketWorkers(workflow, admission, service);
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
      scheduleAvailable(Optional.empty());
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not schedule ticket work", e);
    }
  }

  /** The launcher drives this pass. Scheduled polls keep heartbeats alive during preparation. */
  void prepare() throws InterruptedException {
    final RestartQueue restart = workers.beginPreparation();
    try {
      dreams.ifPresent(DreamWorker::yieldToTickets);
      if (!admission.workSettings().paused()) {
        queue.capture(restart, settings.loadScheduling());
        if (workers.participating(restart)) {
          admission.drainQueue();
          drain(restart);
        }
      }
    } catch (final IOException | RuntimeException failure) {
      log.warn("Could not schedule remaining restart work", failure);
    } finally {
      workers.endPreparation();
    }
    admission.awaitPrepared();
  }

  private void drain(RestartQueue restart) throws IOException, InterruptedException {
    while (!workers.draining() && !admission.workSettings().paused()
        && workers.participating(restart)) {
      final long before = workers.completions();
      scheduleAvailable(Optional.of(restart));
      if (!restart.rescan() && !workers.awaitChange(before)) {
        return;
      }
    }
  }

  private synchronized void scheduleAvailable(Optional<RestartQueue> restart) throws IOException {
    if (workers.draining()
        || service.isPresent() && !queue.reconcile(service.orElseThrow(), workers)
        || restart.isEmpty() && !admission.acceptingWork()) {
      dreams.ifPresent(DreamWorker::yieldToTickets);
      return;
    }
    final BoardSettingsDbo app = settings.loadScheduling();
    final int slots = app.writeParallelism().orElseThrow() - workers.activeCount();
    if (slots <= 0 || !startup.ready()) {
      return;
    }
    final Instant now = Instant.now();
    final List<TicketWorkCandidate> candidates = queue.scan(app, now, workers::isActive, restart);
    if (restart.isEmpty() && candidates.isEmpty() && workers.idle()) {
      dreams.ifPresent(worker -> worker.idle(now));
    } else {
      dreams.ifPresent(DreamWorker::yieldToTickets);
      schedule(candidates, slots, restart);
    }
  }

  private void schedule(List<TicketWorkCandidate> candidates, int slots,
      Optional<RestartQueue> restart) {
    final List<TicketWorkCandidate> waiting = new ArrayList<>(candidates);
    while (slots > 0 && !waiting.isEmpty()) {
      final TicketWorkCandidate candidate =
          TicketWorkOrder.next(waiting, afterBoard).orElseThrow();
      // Drain occupied slots once maintenance wins priority so incoming work cannot starve it.
      if (candidate.ticket().maintenance().isPresent() && workers.activeCount() > 0) {
        return;
      }
      waiting.remove(candidate);
      if (workers.start(candidate, restart)) {
        slots--;
        if (TicketWorkOrder.rotatesAcrossBoards(candidate)) {
          afterBoard = candidate.board().id();
        }
      }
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
