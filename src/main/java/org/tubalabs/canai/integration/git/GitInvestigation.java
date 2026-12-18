package org.tubalabs.canai.integration.git;

import java.nio.file.Path;

public interface GitInvestigation {
  /** Synchronize the existing board checkout and return its tested revision. */
  String refresh(Path board, GitRemote remote, String testing);
}
