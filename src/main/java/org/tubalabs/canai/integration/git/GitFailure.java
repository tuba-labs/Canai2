package org.tubalabs.canai.integration.git;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

/** Stable repository conditions. Text here is independent of the checkout and remote. */
@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor
public enum GitFailure {
  BRANCH_COLLISION("A separate ticket branch.", "The ticket branch matches a board branch."),
  CHECKOUT_CREATE_FAILED("An isolated ticket workspace.", "Could not create the ticket checkout."),
  MERGE_CHECKOUT_FAILED("An isolated merge workspace.", "Could not open the merge workspace."),
  GIT_TIMEOUT("Local Git command completes within 30 seconds.", "The local Git command timed out."),
  TRANSFER_STALLED("Progress during the local Git transfer.",
      "The local Git transfer timed out waiting for progress."),
  LOCAL_GIT_FAILED("Local Git available.", "Could not run local Git."),
  CHECKOUT_EXISTS("A new branch and workspace.",
      "A checkout or branch already exists for this new ticket."),
  BASE_MISSING("Pinned starting commit.", "The ticket checkout has no starting commit."),
  BASE_CHANGED("Original checkout base.", "The ticket's starting commit changed."),
  WRONG_BRANCH("The assigned ticket branch.",
      "The implementation checkout is on a different branch."),
  DETACHED_HEAD("The assigned ticket branch.", "The ticket checkout has a detached HEAD."),
  IMPLEMENTATION_HEAD_CHANGED("HEAD at the prepared ticket commit.",
      "The ticket checkout moved after preparation. Review the Begin implementation hook."),
  BASE_NOT_INCLUDED("Ticket history includes the pinned base.",
      "The ticket branch does not contain its starting commit."),
  DESIGN_HEAD_CHANGED("HEAD at the base.", "The design checkout moved from its starting commit."),
  REWORK_INPUT_CHANGED("Pinned ticket and testing branches.", "The ticket merge inputs changed."),
  REWORK_PENDING("Only the pinned rework merge.",
      "A different merge is pending in the ticket checkout."),
  REWORK_MISSING("Pending or incorporated testing commit.",
      "The prepared testing revision is neither pending nor in the ticket history."),
  REWORK_ALREADY_MERGED("Unpublished source.", "The ticket is already part of testing."),
  REWORK_DIRTY("Clean, unchanged source.", "The ticket checkout changed before rework."),
  PROTECTED_DATA_CHANGED("Unchanged board data.", "The implementation changed Canai board data."),
  NO_TICKET_COMMIT("Commit beyond the base.", "The implementation produced no ticket commit."),
  NO_CORRECTION("A new commit.", "The correction did not change the ticket branch."),
  TICKET_PUBLICATION_FAILED("Local ticket branch updated.", "Ticket branch import failed."),
  TICKET_PUBLICATION_UNCONFIRMED("Imported ticket commit.", "The published ticket branch changed."),
  CHECKPOINT_MISSING("A saved merge.", "Missing merge checkpoint."),
  TESTED_MERGE_MISSING("Verified test iteration.", "Missing the tested ticket merge."),
  VERIFIED_HEAD_CHANGED("Previously verified result.",
      "The verified merge changed before publication."),
  CHECKPOINT_CHANGED("Same inputs and result.", "The saved merge changed before publication."),
  CHECKPOINT_CHANGED_AFTER_PUSH("Same verified checkpoint.",
      "The checkpoint changed after publication was confirmed."),
  PRIOR_PUBLICATION_UNCONFIRMED("Testing contains the verified merge.",
      "Testing no longer contains the previously observed merge."),
  TEST_BRANCH_INVALID("Testing distinct from the ticket branch.", "Set a distinct testing branch."),
  BRANCHES_CHANGED("Unchanged merge branches.", "The merge branches changed."),
  WRONG_TARGET_BRANCH("Checkout on target.", "The merge checkout is on the wrong branch."),
  HEAD_MISMATCH("Reported commit equals HEAD.", "The reported commit does not match HEAD."),
  DIRTY_RESULT("Clean checkout.", "Uncommitted changes remain in the checkout."),
  MERGE_PENDING("Completed merge commit.", "A merge is still pending."),
  MERGE_SOURCE_CHANGED("Pinned merge source.", "The pending merge source changed."),
  EMPTY_MERGE("Changes to testing.", "The merge made no changes to the testing tree."),
  SOURCE_CHANGED("Pinned ticket revision.", "The ticket branch changed during the merge."),
  MERGE_PARENTS("Target then source as parents.", "Unexpected merge parents."),
  MERGE_BOARD_DATA("Unchanged board data.", "Merge changed protected board data."),
  MERGE_TREE_MISSING("Recomputed merge tree.", "Could not establish the expected merge tree."),
  MERGE_CONFLICT_SCOPE("Only conflict resolutions may differ from the computed merge.",
      "Merge changed files outside the expected conflict set."),
  REVERT_HISTORY("Testing as the sole parent.", "Unexpected revert history."),
  REVERT_CONFLICT_SCOPE("Only conflict resolutions may differ from the computed revert.",
      "Unexpected changes outside the revert conflict set."),
  REVERT_CONTENT("Source changes only.", "Missing revert or changed board data."),
  TESTING_FETCH_FAILED("Latest target commit available.", "Could not fetch the target revision."),
  REMOTE_READ_FAILED("Current target revision.", "Could not read the remote before publication."),
  TARGET_MISSING("Pinned target branch.", "Remote did not advertise the target branch."),
  TARGET_CHANGED("Pinned target revision before push.", "The target branch changed."),
  TARGET_CHANGED_DURING_PUSH("Target at the pinned revision.",
      "Push failed and a different target revision was observed."),
  PUSH_FAILED("Successful push.", "Git reported a failed push."),
  PUBLICATION_UNCONFIRMED("Remote target at the verified revision.",
      "Could not confirm the published revision."),
  TRACKING_UPDATE_FAILED("Local tracking ref at the confirmed remote revision.",
      "Could not record the confirmed remote revision locally.");

  private final String expected;
  private final String observed;

  public GitOperationException failure() {
    return new GitOperationException(this, null, null, null);
  }

  public GitOperationException mismatch(String expected, String observed) {
    return new GitOperationException(this, expected, observed, null);
  }

  GitOperationException causedBy(Throwable cause) {
    return causedBy(cause, null, null);
  }

  GitOperationException causedBy(Throwable cause, String expected, String observed) {
    return new GitOperationException(this, expected, observed, cause);
  }
}
