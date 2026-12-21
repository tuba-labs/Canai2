package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

public interface GitBranchSetup {
  Map<String, String> heads(Path source, GitRemote remote);

  void create(Path source, GitRemote remote, String branch, String commit, Set<String> missing);
}
