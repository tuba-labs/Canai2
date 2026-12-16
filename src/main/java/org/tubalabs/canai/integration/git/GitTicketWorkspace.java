package org.tubalabs.canai.integration.git;

import java.nio.file.Path;

/** Local implementation checkout and publication of its reviewed ticket branch. */
public interface GitTicketWorkspace {
  /** New tickets start at the fetched commit. Resumes retain their original checkout. */
  Checkout open(Path board, Path directory, String branch, String deploymentCommit,
      boolean starting);

  String publish(Path board, Checkout checkout, String commitMessage);

  record Checkout(Path directory, String branch, String head, String base) {
  }
}
