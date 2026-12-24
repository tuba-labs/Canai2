package org.tubalabs.canai.app.ticket.execution;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo.Outcome;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer.Span;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.GitOperationException;
import org.tubalabs.canai.integration.git.GitRemote;
import org.tubalabs.canai.integration.git.MergeRefs;

/** Refresh testing on every agent attempt and preserve verified results for recovery. */
record TicketMergePlan(TicketExecution execution, Path board, BoardBaseService boards,
                       GitMerges git) {
  TicketMergeDbo checkpoint() {
    return execution.store().merges().find(execution.id(), TicketMergeDbo.key(execution.id()))
        .orElseThrow(() -> GitFailure.CHECKPOINT_MISSING.failure());
  }

  record Prepared(MergeRefs refs, boolean published) {
  }

  Prepared prepare(BoardBranches branches, TicketDbo ticket, Optional<String> validatedTip,
      Optional<PublicationRetry> retry) {
    final TicketMergeDbo merge = checkpoint();
    retry.ifPresent(item -> item.check(merge));
    if (ticket.releaseCandidate().isPresent()) {
      final MergeRefs release = approved(branches, ticket.releaseCandidate().orElseThrow(), merge);
      return new Prepared(release, false);
    }
    final String test = testingBranch(branches, ticket);
    if (merge.inputs().isPresent()) {
      final MergeRefs pinned = merge.inputs().orElseThrow();
      checkBranches(branches, ticket, pinned);
      // A saved agent reply only applies to its original checkout.
      if (ticket.ticketSubState().orElseThrow()
          != TicketStatus.RUNNING.substate().MICRO_IMPLEMENTATION
          && TicketStepHistory.reusableReply(execution, ticket).isPresent()) {
        return new Prepared(pinned, false);
      }
    }
    final String target = validatedTip.orElseGet(() -> {
      try (final Span ignored = execution.timer().measure(Phase.FETCH)) {
        return git.fetch(board, boards.remote(execution.board()), test);
      }
    });
    if (merge.inputs().filter(refs -> refs.target().equals(target)).isPresent()) {
      return new Prepared(merge.inputs().orElseThrow(), false);
    }
    if (merge.verified().filter(commit -> target.equals(commit)
        || git.includes(board, target, commit)).isPresent()) {
      return new Prepared(merge.inputs().orElseThrow(), true);
    }
    final MergeRefs refs = new MergeRefs(TicketBranchName.forTicket(ticket.metadata()),
        merge.source(), test, target, Optional.empty());
    execution.owned(() -> execution.store().merges().edit(ticket.id(), merge.id(), saved -> {
      if (!saved.equals(merge)) {
        throw GitFailure.CHECKPOINT_CHANGED.failure();
      }
      return saved.toBuilder().inputs(Optional.of(refs)).verified(Optional.empty()).build();
    }));
    return new Prepared(refs, false);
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
    final TicketMergeDbo merge = checkpoint();
    final TicketId owner = merge.withdrawalOf().orElse(ticket.id());
    final int iterations = execution.store().metadata(owner).responseVersion();
    final List<String> tested = IntStream.rangeClosed(1, iterations)
        .filter(iteration -> !execution.store().reviewOnly(owner, iteration))
        .mapToObj(iteration -> execution.store().tested(owner, iteration)
            .flatMap(TicketMergeDbo::verified).orElseThrow(() ->
                GitFailure.TESTED_MERGE_MISSING.failure()))
        .toList().reversed();
    // A confirmed push may have been interrupted before its test iteration was recorded.
    return merge.withdrawalOf().isPresent() && !tested.contains(merge.source())
        ? Stream.concat(Stream.of(merge.source()), tested.stream()).toList() : tested;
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

  TicketMergeDbo checked(MergeRefs refs, String head) {
    final TicketMergeDbo saved = checkpoint();
    if (saved.inputs().filter(refs::equals).isEmpty()
        || saved.verified().filter(head::equals).isEmpty()) {
      throw GitFailure.CHECKPOINT_CHANGED.failure();
    }
    return saved;
  }

  void publish(BoardBranches branches, MergeRefs refs, String head, List<String> reverts,
      boolean confirmOnly) {
    final TicketDbo ticket = execution.owned(execution::ticket);
    final TicketMergeDbo saved = checked(refs, head);
    if (ticket.releaseCandidate().isPresent()) {
      approved(branches, ticket.releaseCandidate().orElseThrow(), saved);
    } else {
      checkBranches(branches, ticket, refs);
    }
    if (confirmOnly) {
      git.confirm(board, boards.remote(execution.board()), refs, head);
    } else if (reverts.isEmpty()) {
      try {
        git.publish(board, writer(refs, head), refs, head);
      } catch (final GitOperationException e) {
        if (ticket.ticketSubState().orElseThrow() == TicketStatus.RUNNING.substate()
            .MICRO_IMPLEMENTATION && e.confirmedTargetChange(refs.target(), head)) {
          throw new MicroTargetChanged(e);
        }
        throw e;
      }
    } else {
      git.publishRevert(board, writer(refs, head), refs, head, reverts);
    }
  }

  // Micro has no merge exchange against which to record a standard automatic retry.
  static final class MicroTargetChanged extends RuntimeException {
    MicroTargetChanged(GitOperationException cause) {
      super(cause);
    }
  }

  GitRemote writer(MergeRefs refs, String head) {
    return execution.board().githubInstallationId() != null
        && git.changesWorkflows(board, refs.target(), head)
        ? boards.workflowRemote(execution.board()) : boards.publicationRemote(execution.board());
  }

  static String testingBranch(BoardBranches branches, TicketDbo ticket) {
    return branches.testingBranch()
        .filter(name -> !name.equals(TicketBranchName.forTicket(ticket.metadata())))
        .orElseThrow(GitFailure.TEST_BRANCH_INVALID::failure);
  }

  static void checkBranches(BoardBranches branches, TicketDbo ticket, MergeRefs refs) {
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
        && branches.testingBranch().filter(refs.sourceBranch()::equals).isPresent())
        .orElseThrow(() -> new GitCheckoutException("The release inputs have changed."));
  }
}
