package org.tubalabs.canai.integration.git;

import java.nio.file.Path;

public interface GitDeployment {
  String origin(Path source);

  String branch(Path source);

  boolean hasMerge(Path source, String previous, String tip);

  void checkout(Path source, String commit, Path destination);
}
