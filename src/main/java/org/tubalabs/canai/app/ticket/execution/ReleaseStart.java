package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.persistence.ReleaseReview;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.GitRemote;
import org.tubalabs.canai.integration.git.MergeRefs;

/** Serialize the snapshot with testing publication, never with an entire agent run. */
@Service
@RequiredArgsConstructor
public class ReleaseStart {
  private final BoardBaseService boards;
  private final GitMerges git;

  public TicketId start(BoardBaseDbo board, TicketGitRepoStorage store, ReleaseCandidate release,
      Supplier<TicketDbo> draft) throws IOException {
    final Path path = boards.checkoutDirectory(board);
    synchronized (store.releases()) {
      if (store.releases().active().isPresent()) {
        throw new TicketOptimisticLockingException("This board already has an active release.");
      }
      new ReleaseReview(store).pending().blockers().stream().findFirst().ifPresent(issue -> {
        throw new TicketOptimisticLockingException(issue.explanation());
      });
      final GitRemote remote = boards.remote(board);
      final String source = git.fetch(path, remote, release.sourceBranch());
      final String target = git.fetch(path, remote, release.targetBranch());
      final MergeRefs refs = new MergeRefs(release.sourceBranch(), source, release.targetBranch(),
          target, Optional.of(release.tagName()));
      final TicketDbo ticket = draft.get();
      store.releases().start(ticket.id(), ticket.version(), refs,
          commit -> git.includes(path, source, commit));
      return ticket.id();
    }
  }
}
