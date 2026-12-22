package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.Optional;

/** Checks the remote testing head. */
public interface GitBranchSync {
  Heads refresh(Path board, GitRemote remote, String testing);

  record Heads(Optional<String> testing) {
  }
}
