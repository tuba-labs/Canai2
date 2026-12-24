package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;

/** Local implementation checkout and publication of its reviewed ticket branch. */
public interface GitTicketWorkspace {
  /** New tickets start at the fetched testing commit. Resumes retain their original checkout. */
  Checkout open(Path board, Path directory, String branch, String testingCommit,
      boolean starting, Optional<WorkspacePool> pool);

  default Checkout open(Path board, Path directory, String branch, String testingCommit,
      boolean starting) {
    return open(board, directory, branch, testingCommit, starting, Optional.empty());
  }

  /** Configure the registered origin for direct agent fetch and push. */
  void configureOrigin(Path directory, String url, Optional<Path> key, String testing);

  /** Bring testing into an unpublished ticket without discarding the prior implementation. */
  Checkout rework(Path board, Checkout checkout, MergeRefs previous, String testingCommit);

  List<Pin> pins(Path board, Path directory, String branch, Optional<String> reworkSource);

  /** Restore a missing local base only from the board's durable ticket pin. */
  void restoreBase(Path board, Path directory, String branch);

  /** Check the prepared refs without touching edits, the index or unresolved conflicts. */
  void verifyImplementation(Path board, Checkout checkout);

  /** Verify the exact checkout and any pending rework merge, without publishing it. */
  void verifyRepair(Path board, Checkout checkout);

  /** Snapshot the index so the verifier cannot silently change the prepared merge. */
  String repairIndex(Path directory);

  void requireTicketSource(Checkout checkout, String path);

  void verifyEdits(Path directory, List<String> expected);

  Optional<String> refreshBlocker(Path directory);

  void recoverRefresh(Path board, Path directory, String branch, Refresh interrupted);

  void refresh(Path board, Path directory, String branch, Refresh request, Runnable restart);

  record Refresh(UUID id, String testing, boolean design) {
  }

  /** Ticket work can fork from older testing. A testing base must itself be on that history. */
  record Pin(Path repository, String revision, boolean testingBase) {
    public Pin(Path repository, String revision) {
      this(repository, revision, false);
    }

    public static Pin testing(Path repository, String revision) {
      return new Pin(repository, revision, true);
    }
  }

  /** All paths changed by the ticket, including both sides of a rename. */
  List<String> changedFiles(Path board, String base, String source);

  Optional<String> pending(Path directory);

  void requireReviewed(Checkout checkout);

  String checkpoint(Path board, Checkout checkout, String message);

  void isolateFailedItem(Path board, Checkout checkout);

  String publish(Path board, Checkout checkout, String commitMessage);

  @Builder(toBuilder = true)
  record Checkout(Path directory, String branch, String head, String base,
                  Optional<String> reworkTarget) {
    public Checkout(Path directory, String branch, String head, String base) {
      this(directory, branch, head, base, Optional.empty());
    }
  }
}
