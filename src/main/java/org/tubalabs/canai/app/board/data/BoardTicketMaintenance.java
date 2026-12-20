package org.tubalabs.canai.app.board.data;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;

/** Dispatch only. Slow archive scans and Git calls never occupy the scheduling thread. */
@Component
@RequiredArgsConstructor
@Slf4j
final class BoardTicketMaintenance {
  private final BoardTicketManager tickets;
  private final DependencyGate dependencies;
  private final ManualTestHookCoverage hooks;
  private final RestartAdmission admission;
  private final Clock clock;
  private final Executor executor;
  private final Map<Task, Instant> next = new ConcurrentHashMap<>();

  @Autowired
  BoardTicketMaintenance(BoardTicketManager tickets, DependencyGate dependencies,
      ManualTestHookCoverage hooks, RestartAdmission admission) {
    this(tickets, dependencies, hooks, admission, Clock.systemUTC(), Thread::startVirtualThread);
  }

  @EventListener(OwnershipAcquired.class)
  void reset() {
    next.clear();
  }

  // Keep display maintenance independent of the worker queue's remote Git checks.
  @Bean(defaultCandidate = false)
  static ThreadPoolTaskScheduler displayScheduler() {
    final ThreadPoolTaskScheduler timer = new ThreadPoolTaskScheduler();
    timer.setThreadNamePrefix("board-refresh-");
    return timer;
  }

  @Scheduled(fixedDelay = 1000, scheduler = "displayScheduler")
  void dispatch() {
    // Keep the snapshot of opened stores within one period of ownership.
    final Optional<Permit> dispatch = admission.reconciliation();
    if (dispatch.isEmpty()) {
      return;
    }
    try (final Permit permit = dispatch.orElseThrow()) {
      tickets.opened().forEach((board, store) -> {
        schedule(new Task(store.checkout(), Job.ACTIVE), store::reconcileActive);
        schedule(new Task(store.checkout(), Job.ARCHIVE), store::reconcileArchive);
        schedule(new Task(store.checkout(), Job.DEPENDENCIES),
            () -> dependencies.verifyForDisplay(board, store));
        schedule(new Task(store.checkout(), Job.HOOKS), () -> hooks.verifyForDisplay(board, store));
      });
    }
  }

  private void schedule(Task task, Runnable action) {
    final Instant due = next.getOrDefault(task, Instant.MIN);
    if (due.isAfter(clock.instant())) {
      return;
    }
    final Optional<Permit> permit = switch (task.job()) {
      case ACTIVE, ARCHIVE -> admission.reconciliation();
      case DEPENDENCIES, HOOKS -> admission.background();
    };
    permit.ifPresent(granted -> start(task, action, granted));
  }

  private void start(Task task, Runnable action, Permit permit) {
    next.put(task, Instant.MAX);
    try {
      executor.execute(() -> {
        try (permit) {
          try {
            action.run();
          } catch (final RuntimeException e) {
            log.warn("Ticket maintenance failed for {}", task.job(), e);
          } finally {
            next.put(task, clock.instant().plusSeconds(task.job().seconds));
          }
        }
      });
    } catch (final RuntimeException | Error e) {
      next.remove(task);
      permit.close();
      throw e;
    }
  }

  private record Task(Path checkout, Job job) {
  }

  @RequiredArgsConstructor
  private enum Job {
    ACTIVE(5), ARCHIVE(300), DEPENDENCIES(15), HOOKS(5);

    private final long seconds;
  }
}
