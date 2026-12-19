package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** Local implementation checkout and publication of its reviewed ticket branch. */
public interface GitTicketWorkspace {
  /** New tickets start at the fetched testing commit. Resumes retain their original checkout. */
  Checkout open(Path board, Path directory, String branch, String testingCommit,
      boolean starting);

  /** Bring testing into an unpublished ticket without discarding the prior implementation. */
  Checkout rework(Path board, Checkout checkout, MergeRefs previous, String testingCommit);

  List<Pin> pins(Path board, Path directory, String branch, Optional<String> reworkSource);

  void refresh(Path board, Path directory, String branch, String testingCommit,
      boolean design, Runnable restart);

  record Pin(Path repository, String revision) {
  }

  String publish(Path board, Checkout checkout, String commitMessage);

  record Checkout(Path directory, String branch, String head, String base,
                  Optional<String> reworkTarget) {
    public Checkout(Path directory, String branch, String head, String base) {
      this(directory, branch, head, base, Optional.empty());
    }
  }
}
