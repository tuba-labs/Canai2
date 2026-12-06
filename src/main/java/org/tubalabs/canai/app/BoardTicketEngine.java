package org.tubalabs.canai.app;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.BoardTicketQueue.Candidate;
import org.tubalabs.canai.app.BoardTicketQueue.Key;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;

@Service
@EnableScheduling
@ConditionalOnProperty(name = "canai.engine.enabled", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
class BoardTicketEngine {
  private final StartupChecks startup;
  private final BoardSettingsManager settings;
  private final BoardTicketQueue queue;
  private final BoardTicketWorkflow workflow;
  private final UUID instance = UUID.randomUUID();
  private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
  private final Map<Key, Active> running = new HashMap<>();
  private String afterBoard = "";

  @Scheduled(fixedDelay = 1000)
  synchronized void poll() {
    renewLeases();
    try {
      final BoardSettingsDbo app = settings.loadScheduling();
      final int limit = app.maxParallelism().orElseThrow();
      if (running.size() >= limit || workers.isShutdown() || !startup.ready()) {
        return;
      }
      final List<Candidate> candidates =
          new ArrayList<>(queue.scan(app, Instant.now(), running::containsKey));
      while (running.size() < limit && !candidates.isEmpty()) {
        final Candidate candidate = BoardTicketQueue.next(candidates, afterBoard).orElseThrow();
        candidates.remove(candidate);
        start(candidate);
      }
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not schedule ticket work", e);
    }
  }

  private void renewLeases() {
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

  private void start(Candidate candidate) {
    try {
      final Optional<TicketLeaseDbo> lease =
          candidate.store().leases().claim(candidate.ticket(), instance, candidate.cutoff());
      if (lease.isEmpty()) {
        return;
      }
      final TicketExecution execution =
          new TicketExecution(candidate.board(), candidate.store(), lease.orElseThrow());
      running.put(candidate.key(), new Active(execution,
          workers.submit(() -> perform(execution, candidate))));
      if (candidate.rank() >= 3) {
        afterBoard = candidate.board().id();
      }
    } catch (final RuntimeException e) {
      log.warn("Could not claim ticket {}", candidate.ticket().id(), e);
    }
  }

  private void perform(TicketExecution execution, Candidate candidate) {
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

  @PreDestroy
  synchronized void stop() {
    workers.shutdownNow();
  }

  private record Active(TicketExecution execution, Future<?> future) {
  }
}
