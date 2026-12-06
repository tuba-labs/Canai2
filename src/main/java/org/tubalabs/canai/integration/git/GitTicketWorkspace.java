package org.tubalabs.canai.integration.git;

import java.nio.file.Path;

/** Local implementation checkout and publication of its reviewed ticket branch. */
public interface GitTicketWorkspace {
  Checkout open(Path board, Path directory, String branch, String deploymentBranch);

  void publish(Path board, Checkout checkout, String commitMessage);

  record Checkout(Path directory, String branch, String head, String base) {
  }
}
