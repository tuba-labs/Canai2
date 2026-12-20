package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.List;

public interface GitMerges {
  String fetch(Path board, GitRemote remote, String branch);

  boolean includes(Path board, String tip, String commit);

  /** Verify ancestry and check for rollback. Inconclusive evidence raises GitCheckoutException. */
  boolean retains(Path repository, String tip, String before, String verified);

  enum Membership {
    RETAINED, OUTDATED, MISSING
  }

  Membership inspect(Path board, GitTicketWorkspace.Pin pin, String before, String verified);

  void open(Path board, Path workspace, MergeRefs refs);

  void repairCheckout(Path board, Path workspace, MergeRefs refs);

  void deploy(Path board, GitRemote remote, MergeRefs refs);

  void tag(Path board, GitRemote remote, MergeRefs refs);

  void openRevert(Path board, Path workspace, MergeRefs refs, List<String> commits);

  String verifyRevert(Path board, Path workspace, MergeRefs refs, List<String> commits,
      List<String> reported);

  void publishRevert(Path board, GitRemote remote, MergeRefs refs, String result,
      List<String> commits);

  String verify(Path board, Path workspace, MergeRefs refs, List<String> reported);

  void publish(Path board, GitRemote remote, MergeRefs refs, String result);
}
