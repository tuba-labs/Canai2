package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.persistence.FileTicketDeletion.Confirmation;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitTicketRefs;
import org.tubalabs.canai.integration.git.GitTicketRefs.Match;
import org.tubalabs.canai.integration.github.GitHubAppException;

@Service
@RequiredArgsConstructor
@Slf4j
public class BoardTicketDeletion {
  private final BoardBaseService boards;
  private final CanaiRuntimeDirectory runtime;
  private final GitTicketRefs refs;

  public Confirmation inspect(BoardBaseDbo board, TicketGitRepoStorage store, TicketId id) {
    final Confirmation snapshot = store.deletion().inspect(id);
    return new Confirmation(snapshot.ticket(), snapshot.blocker()
        .or(() -> branchBlocker(board, snapshot.ticket())));
  }

  public void delete(BoardBaseDbo board, TicketGitRepoStorage store, TicketId id, long version) {
    store.deletion().delete(id, version, ticket -> branchBlocker(board, ticket).ifPresent(reason -> {
      throw new TicketOptimisticLockingException(reason);
    }));
  }

  private Optional<String> branchBlocker(BoardBaseDbo board, TicketMetadata ticket) {
    if (ticket.maintenance().isPresent() || ticket.type() == TicketType.YOLO
        || ticket.type() == TicketType.DREAMING || ticket.type() == TicketType.TEST_FEATURE) {
      return Optional.empty();
    }
    final Set<String> shared = ticket.releaseCandidate()
        .map(release -> Set.of(release.sourceBranch(), release.targetBranch())).orElseGet(Set::of);
    try {
      return refs.find(boards.checkoutDirectory(board),
          TicketWorkspace.directory(runtime, board, ticket.id()), () -> boards.remote(board),
          branch -> TicketBranchName.belongsTo(ticket, branch), shared)
          .map(BoardTicketDeletion::describe);
    } catch (final IOException | GitCheckoutException | GitHubAppException
                   | IllegalArgumentException e) {
      log.warn("Could not verify branches for ticket {} on board {}", ticket.id(), board.id(), e);
      return Optional.of("Could not verify ticket branches. Check repository access and try again.");
    }
  }

  private static String describe(Match match) {
    final String branch = match.branch();
    return switch (match.origin()) {
      case BOARD -> "The board checkout has ticket branch " + branch + ".";
      case WORKSPACE -> "The ticket workspace has branch " + branch + ".";
      case REMOTE -> "The board remote has ticket branch " + branch + ".";
      case RESERVATION -> "Workspace preparation reserved ticket branch " + branch + ".";
    };
  }
}
