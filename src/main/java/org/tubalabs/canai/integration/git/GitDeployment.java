package org.tubalabs.canai.integration.git;

import java.nio.file.Path;

public interface GitDeployment {
  boolean hasMerge(Path source, String previous, String tip);

  void checkout(Path source, String commit, Path destination);
}
