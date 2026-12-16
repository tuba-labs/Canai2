package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.Optional;

/** Checks both remote heads, fetching deployment only when both are visible. */
public interface GitBranchSync {
  Heads refresh(Path board, GitRemote remote, String testing, String deployment);

  record Heads(Optional<String> testing, Optional<String> deployment) {
  }
}
