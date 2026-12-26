package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

public interface GitBranchSetup {
  /** An empty selection alone says nothing about hidden branches or other refs. */
  record Listing(Map<String, String> heads, boolean emptyRemote) {
  }

  Listing list(Path source, GitRemote remote);

  void initialize(Path source, GitRemote remote);

  void create(Path source, GitRemote remote, String branch, String commit, Set<String> missing);
}
