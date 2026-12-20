package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.List;

public interface GitMerges {
  String fetch(Path board, GitRemote remote, String branch);

  boolean includes(Path board, String tip, String commit);

  Membership testing(Path repository, String tip, String before, String verified);

  Membership inspect(Path board, GitTicketWorkspace.Pin pin, String before, String verified);

  /** Only ambiguity with a complete, path-scoped comparison can be reviewed. */
  record Membership(Status status, String files, String diff) {
    public enum Status {
      RETAINED, OUTDATED, MISSING, AMBIGUOUS, UNAVAILABLE, FAILED, INVALID
    }

    public static final Membership RETAINED = new Membership(Status.RETAINED);
    public static final Membership OUTDATED = new Membership(Status.OUTDATED);
    public static final Membership MISSING = new Membership(Status.MISSING);
    public static final Membership UNAVAILABLE = new Membership(Status.UNAVAILABLE);
    public static final Membership FAILED = new Membership(Status.FAILED);
    public static final Membership INVALID = new Membership(Status.INVALID);

    private Membership(Status status) {
      this(status, "", "");
    }

    public Membership {
      if (status == Status.AMBIGUOUS && (files.isBlank() || diff.isBlank())) {
        throw new IllegalArgumentException("Missing prerequisite comparison.");
      }
    }
  }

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
