package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.List;

public interface GitMerges {
  String fetch(Path board, GitRemote remote, String branch);

  boolean includes(Path board, String tip, String commit);

  boolean changesWorkflows(Path board, String target, String result);

  void confirm(Path board, GitRemote reader, MergeRefs refs, String result);

  /** Validate the checkpoint and its ancestry on the current testing branch. */
  Membership testing(Path repository, String tip, String before, String verified);

  /** Check a workspace pin against a checkpoint already validated on testing. */
  Membership inspect(Path board, GitTicketWorkspace.Pin pin, String before, String verified);

  enum Membership {
    RETAINED, OUTDATED, MISSING, UNAVAILABLE, FAILED, INVALID
  }

  /** Build the testing commit from a reviewed ticket that already contains testing. */
  String integrated(Path board, MergeRefs refs);

  void open(Path board, Path workspace, MergeRefs refs);

  boolean hasConflicts(Path workspace);

  void repairCheckout(Path board, Path workspace, MergeRefs refs);

  void candidate(Path board, GitRemote remote, MergeRefs refs);

  void report(Path board, GitRemote remote, MergeRefs refs, boolean approved, String filename,
      String markdown);

  void tag(Path board, GitRemote remote, MergeRefs refs);

  void openRevert(Path board, Path workspace, MergeRefs refs, List<String> commits);

  String verifyRevert(Path board, Path workspace, MergeRefs refs, List<String> commits,
      List<String> reported);

  void publishRevert(Path board, GitRemote remote, MergeRefs refs, String result,
      List<String> commits);

  String verify(Path board, Path workspace, MergeRefs refs, List<String> reported);

  void publish(Path board, GitRemote remote, MergeRefs refs, String result);
}
