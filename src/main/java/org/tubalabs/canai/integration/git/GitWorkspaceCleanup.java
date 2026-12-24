package org.tubalabs.canai.integration.git;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Retire verified checkouts under the ticket lock. Retry disposal outside the lock. */
public interface GitWorkspaceCleanup {
  record Publication(MergeRefs refs, String result, List<Path> merges) {
  }

  void retire(Path board, Path root, List<Publication> history, WorkspacePool pool)
      throws IOException;

  void trim(WorkspacePool pool) throws IOException;

  void purge(Path root) throws IOException;

  void discard(Path workspace, String branch) throws IOException;
}
