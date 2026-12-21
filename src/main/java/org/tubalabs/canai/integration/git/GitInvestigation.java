package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer;

public interface GitInvestigation {
  /** Synchronize the existing board checkout and return its tested revision. */
  default String refresh(Path board, GitRemote remote, String testing) {
    return refresh(board, remote, testing, new PreparationTimer());
  }

  String refresh(Path board, GitRemote remote, String testing, PreparationTimer timer);
}
