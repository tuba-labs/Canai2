package org.tubalabs.canai.demo;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.tubalabs.canai.integration.git.GitBranchSetup;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitRemote;

final class UiDemoBranches implements GitBranchSetup {
  private static final String HEAD = "a5b462c0123456789abcdef0123456789abcdef0";
  private final Map<Path, Map<String, String>> repositories = new HashMap<>();

  @Override
  public synchronized Listing list(Path source, GitRemote remote) {
    if (remote.url().endsWith("/private.git")) {
      throw new GitCheckoutException("Demo access denied.");
    }
    final Map<String, String> heads = repositories.computeIfAbsent(source, ignored -> new HashMap<>(
        remote.url().endsWith("/ui-demo.git") ? Map.of("test", HEAD, "deploy", HEAD)
            : remote.url().endsWith("/empty.git") ? Map.of() : Map.of("main", HEAD)));
    return new Listing(new TreeMap<>(heads), heads.isEmpty());
  }

  @Override
  public synchronized void initialize(Path source, GitRemote remote) {
    if (!list(source, remote).emptyRemote()) {
      throw new GitCheckoutException("Demo repository changed.");
    }
    repositories.get(source).putAll(Map.of("main", HEAD, "test", HEAD));
  }

  @Override
  public synchronized void create(Path source, GitRemote remote, String branch, String commit,
      Set<String> missing) {
    final Map<String, String> refs = repositories.get(source);
    if (!commit.equals(refs.get(branch)) || missing.stream().anyMatch(refs::containsKey)) {
      throw new GitCheckoutException("Demo branch changed.");
    }
    missing.forEach(name -> refs.put(name, commit));
  }
}
