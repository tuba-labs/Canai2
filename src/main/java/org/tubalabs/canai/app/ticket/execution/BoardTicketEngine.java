package org.tubalabs.canai.app.ticket.execution;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.startup.StartupChecks;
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
  private String afterBoard = "";

  BoardTicketEngine(StartupChecks startup, BoardSettingsManager settings, BoardTicketQueue queue,
      BoardTicketWorkflow workflow) {
    this.startup = startup;
    this.settings = settings;
    this.queue = queue;
    this.workers = new TicketWorkers(workflow);
  }

  @Scheduled(fixedDelay = 1000)
  synchronized void poll() {
    workers.renewLeases();
    if (workers.draining()) {
      return;
    }
    try {
      final BoardSettingsDbo app = settings.loadScheduling();
      final int limit = app.maxParallelism().orElseThrow();
      if (workers.activeCount() >= limit || !startup.ready()) {
        return;
      }
      final List<TicketWorkCandidate> candidates =
          new ArrayList<>(queue.scan(app, Instant.now(), workers::isActive));
      while (workers.activeCount() < limit && !candidates.isEmpty()) {
        final TicketWorkCandidate candidate = TicketWorkOrder.next(candidates, afterBoard)
            .orElseThrow();
        candidates.remove(candidate);
        if (workers.start(candidate) && TicketWorkOrder.rotatesAcrossBoards(candidate)) {
          afterBoard = candidate.board().id();
        }
      }
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not schedule ticket work", e);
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
