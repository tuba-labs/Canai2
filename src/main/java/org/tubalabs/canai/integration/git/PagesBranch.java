package org.tubalabs.canai.integration.git;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

public interface PagesBranch {
  String NAME = "gh-pages";

  void publish(Path directory, GitRemote remote, String message, Map<String, byte[]> files)
      throws IOException;

  boolean published(Path directory, GitRemote remote, String message) throws IOException;
}
