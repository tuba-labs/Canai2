package org.tubalabs.canai.app.ticket.cleanup;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.WorkspacePoolReduced;
import org.tubalabs.canai.app.ticket.execution.TicketWorkerActivity;
import org.tubalabs.canai.app.ticket.execution.TicketWorkerFinished;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.git.GitWorkspaceCleanup;
import org.tubalabs.canai.integration.git.GitWorkspaceCleanup.Publication;
import org.tubalabs.canai.integration.git.WorkspacePool;
import org.tubalabs.canai.tools.RepositoryFiles;

@Component
@RequiredArgsConstructor
@Slf4j
public final class TicketWorkspaceCleanup {
  private final CanaiRuntimeDirectory runtime;
  private final BoardBaseService boards;
  private final Optional<TicketWorkerActivity> workers;
  private final RestartAdmission admission;
  private final GitWorkspaceCleanup git;
  private final WorkspacePools pools;

  @EventListener
  public void finished(TicketWorkerFinished event) {
    try {
      if (admission.acceptingWork() && !Thread.currentThread().isInterrupted()) {
        final Path source = boards.sourceCheckoutDirectory(event.board());
        check(event.board(), event.store(), event.id(), pools.forBoard(event.board(), source));
      }
    } catch (final IOException | RuntimeException failure) {
      log.debug("Deferring workspace cleanup for {}", event.id(), failure);
    }
  }

  @EventListener
  void reduced(WorkspacePoolReduced event) {
    try {
      git.trim(pools.forBoard(event.board(), boards.sourceCheckoutDirectory(event.board())));
    } catch (final IOException | RuntimeException failure) {
      log.warn("Will retry workspace pool reduction for {}", event.board().id(), failure);
    }
  }

  public void scan(BoardBaseDbo board, TicketGitRepoStorage store) throws IOException {
    final Path source = boards.sourceCheckoutDirectory(board);
    final RepositoryFiles files = new RepositoryFiles(runtime.path());
    final Path runs = runtime.runs().resolve(board.id());
    if (!files.directory(runs)) {
      return;
    }
    final WorkspacePool pool = pools.forBoard(board, source);
    git.trim(pool);
    for (final TicketId id : store.cachedIds()) {
      if (!admission.acceptingWork() || Thread.currentThread().isInterrupted()) {
        return;
      }
      check(board, store, id, pool);
    }
  }

  private void check(BoardBaseDbo board, TicketGitRepoStorage store, TicketId id,
      WorkspacePool pool) {
    final Path root = runtime.runs().resolve(board.id()).resolve(id.value());
    try {
      final RepositoryFiles files = new RepositoryFiles(runtime.path());
      if (files.entries(root).stream().noneMatch(TestedWorkspaces::candidate)) {
        return;
      }
      // Claims, refresh reservations, fix requests and archive moves use this same lock.
      store.readConsistently(id, () -> {
        if (workers.filter(live -> live.activeTickets(board.id()).contains(id)).isEmpty()) {
          final List<Publication> history = new TestedWorkspaces(store, files, root).read(id);
          if (!history.isEmpty()) {
            git.retire(pool.source(), root, history, pool);
          }
        }
        return null;
      });
    } catch (final IOException | RuntimeException failure) {
      log.debug("Keeping ticket workspaces for {}", id, failure);
    }
    try {
      git.purge(root);
    } catch (final IOException | RuntimeException failure) {
      log.warn("Will retry disposal of retired workspaces for {}", id, failure);
    }
  }
}
