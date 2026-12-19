package org.tubalabs.canai.app.ticket.execution;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Kind;
import org.tubalabs.canai.board.BoardSettingsDbo;

@Service
@EnableScheduling
@ConditionalOnProperty(name = "canai.engine.enabled", matchIfMissing = true)
@Slf4j
class BoardTicketEngine {
  private final StartupChecks startup;
  private final BoardSettingsManager settings;
  private final BoardTicketQueue queue;
  private final TicketWorkers workers;
  private final Map<Kind, String> afterBoard = new EnumMap<>(Kind.class);

  BoardTicketEngine(StartupChecks startup, BoardSettingsManager settings, BoardTicketQueue queue,
      BoardTicketWorkflow workflow) {
    this.startup = startup;
    this.settings = settings;
    this.queue = queue;
    this.workers = new TicketWorkers(workflow);
  }

  private final AtomicBoolean polling = new AtomicBoolean();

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
    workers.renewLeases();
    if (workers.draining()) {
      return;
    }
    try {
      final BoardSettingsDbo app = settings.loadScheduling();
      final long writes = app.writeParallelism().orElseThrow() - workers.activeCount(Kind.WRITE);
      final long designs = app.readOnlyParallelism().orElseThrow()
          - workers.activeCount(Kind.DESIGN);
      if ((writes <= 0 && designs <= 0) || !startup.ready()) {
        return;
      }
      final List<TicketWorkCandidate> candidates =
          queue.scan(app, Instant.now(), workers::isActive);
      schedule(candidates, Kind.WRITE, writes);
      schedule(candidates, Kind.DESIGN, designs);
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not schedule ticket work", e);
    }
  }

  private void schedule(List<TicketWorkCandidate> candidates, Kind kind, long slots) {
    if (slots <= 0) {
      return;
    }
    final List<TicketWorkCandidate> waiting = new ArrayList<>(candidates);
    waiting.removeIf(candidate -> candidate.kind() != kind);
    while (slots > 0 && !waiting.isEmpty()) {
      final TicketWorkCandidate candidate =
          TicketWorkOrder.next(waiting, afterBoard.getOrDefault(kind, "")).orElseThrow();
      waiting.remove(candidate);
      if (workers.start(candidate)) {
        slots--;
        if (TicketWorkOrder.rotatesAcrossBoards(candidate)) {
          afterBoard.put(kind, candidate.board().id());
        }
      }
    }
  }

  synchronized void beginDrain() {
    workers.beginDrain();
  }

  void awaitIdle() throws InterruptedException {
    workers.awaitIdle();
  }

  @PreDestroy
  synchronized void stop() {
    workers.stop();
  }
}
