package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.HookCoverageChanged;
import org.tubalabs.canai.app.ticket.cleanup.TicketWorkspaceCleanup;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.board.CacheLifetimesDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Slow archive scans and Git calls never occupy the scheduling thread. */
@Component
@RequiredArgsConstructor
@Slf4j
final class BoardTicketMaintenance {
  private final BoardTicketManager tickets;
  private final DependencyGate dependencies;
  private final ManualTestHookCoverage hooks;
  private final RestartAdmission admission;
  private final BoardMemoryManager memories;
  private final BoardSettingsManager settings;
  private final TicketWorkspaceCleanup workspaces;
  private final BoardActivity activity;
  private final Clock clock;
  private final Executor executor;
  private final Map<Task, Instant> finished = new ConcurrentHashMap<>();
  private final Set<Task> requested = ConcurrentHashMap.newKeySet();

  @Autowired
  BoardTicketMaintenance(BoardTicketManager tickets, DependencyGate dependencies,
      ManualTestHookCoverage hooks, RestartAdmission admission, BoardMemoryManager memories,
      BoardSettingsManager settings, TicketWorkspaceCleanup workspaces, BoardActivity activity) {
    this(tickets, dependencies, hooks, admission, memories, settings, workspaces, activity,
        Clock.systemUTC(), Thread::startVirtualThread);
  }

  @EventListener(OwnershipAcquired.class)
  void reset() {
    finished.clear();
    requested.clear();
  }

  @EventListener
  void invalidate(HookCoverageChanged change) {
    requested.add(new Task(change.board().id(), Job.HOOKS));
  }

  void reloadTickets(BoardBaseDbo board) {
    requested.add(new Task(board.id(), Job.ACTIVE));
    requested.add(new Task(board.id(), Job.ARCHIVE));
  }

  void clearCoverage(BoardBaseDbo board) {
    hooks.invalidate(board);
    requested.add(new Task(board.id(), Job.HOOKS));
  }

  void refreshed(BoardBaseDbo board, TicketGitRepoStorage store) {
    completed(board, Job.ACTIVE);
    completed(board, Job.ARCHIVE);
    dependencies.verifyForDisplay(board, store);
    completed(board, Job.DEPENDENCIES);
    if (hooks.verifyForDisplay(board, store)) {
      completed(board, Job.HOOKS);
    }
  }

  private void completed(BoardBaseDbo board, Job job) {
    finished.compute(new Task(board.id(), job),
        (task, previous) -> previous == Instant.MAX ? previous : clock.instant());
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
      tickets.opened().forEach(this::scheduleTickets);
      memories.catalogs().forEach((board, catalog) -> {
        final CacheLifetimesDbo times = settings.cacheLifetimes(board);
        schedule(new Task(board.id(), Job.PRODUCTS), times.knowledge(), catalog::refreshProducts);
        schedule(new Task(board.id(), Job.LESSONS), times.lessons(), catalog::refreshCategories);
      });
      memories.reviewQueues().forEach((board, queue) ->
          schedule(new Task(board.id(), Job.REVIEWS), settings.cacheLifetimes(board).reviews(),
              queue::refreshReviews));
    }
  }

  private void scheduleTickets(BoardBaseDbo board, TicketGitRepoStorage store) {
    final CacheLifetimesDbo times = settings.cacheLifetimes(board);
    scan(board, Job.ACTIVE, times.tickets(), store);
    scan(board, Job.ARCHIVE, times.tickets(), store);
    schedule(new Task(board.id(), Job.WORKSPACES), 60, () -> workspaces.scan(board, store));
    schedule(new Task(board.id(), Job.DEPENDENCIES), 15,
        () -> dependencies.verifyForDisplay(board, store));
    final Task coverage = new Task(board.id(), Job.HOOKS);
    schedule(coverage, times.backgroundStatus(), () -> {
      if (!hooks.verifyForDisplay(board, store)) {
        // An overlapping manual check may still be using an invalidated snapshot.
        requested.add(coverage);
      }
    });
  }

  private void scan(BoardBaseDbo board, Job job, int lifetime, TicketGitRepoStorage store) {
    final boolean archive = job == Job.ARCHIVE;
    final int seconds = store.retryNeeded(archive) ? Math.min(5, lifetime) : lifetime;
    schedule(new Task(board.id(), job), seconds, () -> store.reloadTickets(archive));
  }

  private void schedule(Task task, int seconds, Refresh action) {
    if (suspended(task)) {
      return;
    }
    final Instant last = finished.computeIfAbsent(task, ignored -> switch (task.job()) {
      case PRODUCTS, LESSONS, REVIEWS -> clock.instant();
      default -> Instant.MIN;
    });
    if (last == Instant.MAX
        || !requested.contains(task) && last.plusSeconds(seconds).isAfter(clock.instant())) {
      return;
    }
    final Optional<Permit> permit = switch (task.job()) {
      case ACTIVE, ARCHIVE -> admission.reconciliation();
      default -> admission.background();
    };
    permit.ifPresent(granted -> start(task, action, granted));
  }

  private boolean suspended(Task task) {
    return switch (task.job()) {
      case ACTIVE, ARCHIVE, DEPENDENCIES, HOOKS ->
          !requested.contains(task) && activity.paused(task.board());
      default -> false;
    };
  }

  private void start(Task task, Refresh action, Permit permit) {
    finished.put(task, Instant.MAX);
    try {
      executor.execute(() -> {
        try (permit) {
          try {
            if (suspended(task)) {
              return;
            }
            // A request arriving during the scan must trigger another pass.
            requested.remove(task);
            action.run();
          } catch (final IOException | RuntimeException e) {
            log.warn("Board maintenance failed for {}", task.job(), e);
          } finally {
            finished.put(task, clock.instant());
          }
        }
      });
    } catch (final RuntimeException | Error e) {
      finished.remove(task);
      permit.close();
      throw e;
    }
  }

  private record Task(String board, Job job) {
  }

  private enum Job {
    ACTIVE, ARCHIVE, DEPENDENCIES, HOOKS, PRODUCTS, LESSONS, REVIEWS, WORKSPACES
  }

  private interface Refresh {
    void run() throws IOException;
  }
}
