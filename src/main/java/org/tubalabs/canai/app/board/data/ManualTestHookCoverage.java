package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.deployment.DeploymentLauncher;
import org.tubalabs.canai.app.jobs.BoardJob;
import org.tubalabs.canai.app.jobs.JobHistory;
import org.tubalabs.canai.app.jobs.JobHistory.History;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.DeploymentSuccessDbo;
import org.tubalabs.canai.app.settings.ManualTestHookSuccessDbo;
import org.tubalabs.canai.app.settings.ManualTestHookSuccesses;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitMerges;

/** Check local Git history off the request thread. Publish only the current testing iterations. */
@Component
@RequiredArgsConstructor
@Slf4j
public class ManualTestHookCoverage {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final ManualTestHookSuccesses successes;
  private final GitMerges git;
  private final DeploymentLauncher launcher;
  private final BoardHookSettings hooks;
  private final JobHistory history;
  private final Map<String, AtomicReference<Snapshot>> published = new ConcurrentHashMap<>();

  @EventListener(OwnershipAcquired.class)
  void clear() {
    published.clear();
  }

  void invalidate(BoardBaseDbo board) {
    published.remove(board.id());
  }

  private AtomicReference<Snapshot> publication(BoardBaseDbo board) {
    return published.computeIfAbsent(board.id(), ignored -> new AtomicReference<>());
  }

  public Display display(BoardBaseDbo board, Optional<String> branch) {
    final Snapshot snapshot = publication(board).get();
    if (snapshot == null || branch.filter(snapshot.success().testingBranch()::equals).isEmpty()) {
      return new Display(false, Map.of());
    }
    return snapshot.display();
  }

  public static Optional<TicketMergeDbo> tested(TicketGitRepoStorage view, TicketMetadata ticket) {
    if (ticket.status() != TicketStatus.TEST) {
      return Optional.empty();
    }
    try {
      return view.tested(ticket.id(), ticket.responseVersion());
    } catch (final TicketDataException e) {
      // Missing evidence must not disable the other Manual test controls.
      return Optional.empty();
    }
  }

  /** Returns false when another coverage job owns the check. */
  public boolean verifyForDisplay(BoardBaseDbo board, TicketGitRepoStorage store) {
    final History runs = history.forJob(board, BoardJob.COVERAGE);
    if (!runs.start(Instant.now(), 0)) {
      return false;
    }
    verify(board, store, runs, false);
    return true;
  }

  public void verifyNow(BoardBaseDbo board, TicketGitRepoStorage store, History runs) {
    verify(board, store, runs, true);
  }

  private void verify(BoardBaseDbo board, TicketGitRepoStorage store, History runs, boolean fresh) {
    // Invalidation detaches this slot even if Git is still checking old evidence.
    final AtomicReference<Snapshot> slot = publication(board);
    try {
      final Optional<String> branch = settings.loadBranches(board).testingBranch();
      final boolean managed = launcher.manages(board);
      final boolean application = !managed && !hooks.load(board).deployment().command().isBlank();
      final Optional<ManualTestHookSuccessDbo> latest = branch.isEmpty() ? Optional.empty()
          : evidence(board, branch.orElseThrow(), managed, application);
      if (latest.isEmpty()) {
        slot.set(null);
        runs.finish(Instant.now(), "Warning", "No deployment evidence.");
        return;
      }
      final Snapshot result = check(board, store.display(), latest.orElseThrow(),
          managed || application, fresh ? null : slot.get());
      slot.set(result);
      final Map<TicketMergeDbo, Boolean> results = result.display().results();
      final long covered = results.values().stream().filter(Boolean::booleanValue).count();
      runs.finish(Instant.now(), covered == results.size() ? "Successful" : "Warning",
          covered + " of " + results.size() + " tested revisions covered");
    } catch (final IOException | RuntimeException e) {
      runs.finish(Instant.now(), "Failed", "Cannot verify coverage.");
      slot.set(null);
      log.warn("Could not read manual test hook evidence for {}", board.id(), e);
    }
  }

  private Optional<ManualTestHookSuccessDbo> evidence(BoardBaseDbo board, String branch,
      boolean managed, boolean application) throws IOException {
    // Other hooks can still succeed before deployment. Never substitute their exit status.
    if (managed) {
      return launcher.confirmed(board, branch)
          .map(commit -> new ManualTestHookSuccessDbo(branch, commit));
    }
    if (application) {
      return successes.deployment(board, branch).map(DeploymentSuccessDbo::revision);
    }
    return successes.latest(board, branch);
  }

  private Snapshot check(BoardBaseDbo board, TicketGitRepoStorage view,
      ManualTestHookSuccessDbo success, boolean deployed, Snapshot previous) throws IOException {
    final Path source = boards.sourceCheckoutDirectory(board);
    final Map<TicketMergeDbo, Boolean> cached =
        previous != null && previous.success().equals(success)
            ? previous.display().results() : Map.of();
    final Map<TicketMergeDbo, Boolean> results = new HashMap<>();
    for (final TicketMetadata ticket : view.tickets().listActive()) {
      final Optional<TicketMergeDbo> tested = tested(view, ticket);
      if (tested.flatMap(TicketMergeDbo::inputs).filter(refs -> refs.tag().isEmpty()
          && refs.targetBranch().equals(success.testingBranch())).isEmpty()) {
        continue;
      }
      final TicketMergeDbo merge = tested.orElseThrow();
      try {
        results.put(merge, cached.containsKey(merge) ? cached.get(merge)
            : git.includes(source, success.commit(), merge.verified().orElseThrow()));
      } catch (final GitCheckoutException e) {
        // Retry inconclusive checks on the next pass, independently of confirmed exclusions.
        log.warn("Could not check manual test hook for {}", ticket.id(), e);
      }
    }
    return new Snapshot(success, new Display(deployed, Map.copyOf(results)));
  }

  private record Snapshot(ManualTestHookSuccessDbo success, Display display) {
  }

  public record Display(boolean deployed, Map<TicketMergeDbo, Boolean> results)
      implements Predicate<TicketMergeDbo> {
    @Override
    public boolean test(TicketMergeDbo merge) {
      return results.getOrDefault(merge, false);
    }
  }
}
