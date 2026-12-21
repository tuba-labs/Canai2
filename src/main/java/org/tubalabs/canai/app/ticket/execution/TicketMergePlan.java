package org.tubalabs.canai.app.ticket.execution;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo.Outcome;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.MergeRefs;

/** Refresh testing on every agent attempt and preserve verified results for recovery. */
record TicketMergePlan(TicketExecution execution, Path board, BoardBaseService boards,
                       GitMerges git) {
  TicketMergeDbo checkpoint() {
    return execution.store().merges().find(execution.id(), TicketMergeDbo.key(execution.id()))
        .orElseThrow(() -> GitFailure.CHECKPOINT_MISSING.failure());
  }

  MergeRefs prepare(BoardBranches branches, TicketDbo ticket, Optional<String> validatedTip) {
    final TicketMergeDbo merge = checkpoint();
    if (ticket.releaseCandidate().isPresent()) {
      return approved(branches, ticket.releaseCandidate().orElseThrow(), merge);
    }
    final String test = testingBranch(branches, ticket);
    if (merge.inputs().isPresent()) {
      final MergeRefs pinned = merge.inputs().orElseThrow();
      checkBranches(branches, ticket, pinned);
      // A saved agent reply only applies to its original checkout.
      if (TicketStepHistory.reusableReply(execution, ticket).isPresent()) {
        return pinned;
      }
    }
    final String target = validatedTip.orElseGet(() ->
        git.fetch(board, boards.remote(execution.board()), test));
    if (merge.verified().filter(commit -> git.includes(board, target, commit)).isPresent()
        || merge.inputs().filter(refs -> refs.target().equals(target)).isPresent()) {
      return merge.inputs().orElseThrow();
    }
    final MergeRefs refs = new MergeRefs(TicketBranchName.forTicket(ticket.metadata()),
        merge.source(), test, target, Optional.empty());
    execution.owned(() -> execution.store().merges().edit(ticket.id(), merge.id(),
        saved -> saved.toBuilder().inputs(Optional.of(refs)).verified(Optional.empty()).build()));
    return refs;
  }

  Path workspace(Path root, MergeRefs refs, boolean revert) {
    // A corrected source must never reuse the failed merge directory for the same target.
    final TicketMergeDbo merge = checkpoint();
    final Path attempt = merge.reworkExchange()
        .map(id -> root.resolve("rework-" + id))
        .orElseGet(() -> execution.store().refreshes().history(execution.id()).reversed().stream()
            .filter(item -> item.outcome() == Outcome.RESTARTED).findFirst()
            .map(item -> root.resolve("refreshed-" + item.id())).orElse(root));
    final Path directory = execution.store().reviews().history(execution.id()).reversed().stream()
        .filter(item -> item.choice() == DependencyReviewDbo.Choice.CORRECT).findFirst()
        .map(item -> attempt.resolve("correction-" + item.id())).orElse(attempt);
    if (!revert && merge.implementation().isPresent()
        && !execution.store().aiTests().decisions(execution.id()).isEmpty()) {
      return directory.resolve("review-" + merge.implementation().orElseThrow().exchange())
          .resolve("merge-" + refs.target());
    }
    return directory.resolve((revert ? "revert-" : "merge-") + refs.target());
  }

  List<String> reverts(TicketDbo ticket) {
    return IntStream.rangeClosed(1, ticket.responseVersion())
        .mapToObj(iteration -> execution.store().tested(ticket.id(), iteration)
            .flatMap(TicketMergeDbo::verified).orElseThrow(() ->
                GitFailure.TESTED_MERGE_MISSING.failure()))
        .toList().reversed();
  }

  String verify(Path workspace, MergeRefs refs, List<String> evidence, List<String> reverts) {
    final TicketMergeDbo merge = checkpoint();
    final String head = reverts.isEmpty() ? git.verify(board, workspace, refs, evidence)
        : git.verifyRevert(board, workspace, refs, reverts, evidence);
    if (merge.verified().isEmpty()) {
      execution.owned(() -> execution.store().merges().edit(execution.id(), merge.id(),
          saved -> saved.toBuilder().verified(Optional.of(head)).build()));
    } else if (!merge.verified().orElseThrow().equals(head)) {
      throw GitFailure.VERIFIED_HEAD_CHANGED.mismatch(merge.verified().orElseThrow(), head);
    }
    return head;
  }

  void publish(BoardBranches branches, MergeRefs refs, String head, List<String> reverts) {
    final TicketDbo ticket = execution.owned(execution::ticket);
    final TicketMergeDbo saved = checkpoint();
    if (saved.inputs().filter(refs::equals).isEmpty()
        || saved.verified().filter(head::equals).isEmpty()) {
      throw GitFailure.CHECKPOINT_CHANGED.failure();
    }
    if (ticket.releaseCandidate().isPresent()) {
      approved(branches, ticket.releaseCandidate().orElseThrow(), saved);
    } else {
      checkBranches(branches, ticket, refs);
    }
    if (reverts.isEmpty()) {
      git.publish(board, boards.publicationRemote(execution.board()), refs, head);
    } else {
      git.publishRevert(board, boards.publicationRemote(execution.board()), refs, head, reverts);
    }
  }

  private static String testingBranch(BoardBranches branches, TicketDbo ticket) {
    return branches.testingBranch()
        .filter(name -> !name.equals(TicketBranchName.forTicket(ticket.metadata())))
        .orElseThrow(GitFailure.TEST_BRANCH_INVALID::failure);
  }

  private static void checkBranches(BoardBranches branches, TicketDbo ticket, MergeRefs refs) {
    if (!refs.targetBranch().equals(testingBranch(branches, ticket))
        || !refs.sourceBranch().equals(TicketBranchName.forTicket(ticket.metadata()))
        || refs.tag().isPresent()) {
      throw GitFailure.BRANCHES_CHANGED.failure();
    }
  }

  static MergeRefs approved(BoardBranches branches, ReleaseCandidate release,
      TicketMergeDbo merge) {
    return merge.inputs().filter(refs -> refs.source().equals(release.commitId())
        && refs.sourceBranch().equals(release.sourceBranch())
        && refs.targetBranch().equals(release.targetBranch())
        && refs.tag().filter(release.tagName()::equals).isPresent()
        && branches.testingBranch().filter(refs.sourceBranch()::equals).isPresent()
        && branches.deploymentBranch().filter(refs.targetBranch()::equals).isPresent())
        .orElseThrow(() -> new GitCheckoutException("The release inputs have changed."));
  }
}
