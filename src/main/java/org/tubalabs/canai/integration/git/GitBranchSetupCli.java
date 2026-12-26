package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

@Component
final class GitBranchSetupCli implements GitBranchSetup {
  private static final String HEADS = "refs/heads/";

  @Override
  public Listing list(Path source, GitRemote remote) {
    final Map<String, String> branches = new TreeMap<>();
    final ProcessBuilder command = remote.command(List.of("ls-remote", "--", remote.url()));
    final String output = LocalGitCommand.run(source, command, Optional.empty(), true)
        .require("List remote refs");
    for (final String line : output.lines().toList()) {
      final String[] parts = line.split("\\t", 2);
      if (parts.length == 2 && parts[1].startsWith(HEADS) && MergeRefs.validCommit(parts[0])) {
        final String name = parts[1].substring(HEADS.length());
        if (GitRefNames.validBranch(name)) {
          branches.put(name, parts[0]);
        }
      }
    }
    return new Listing(branches, output.isEmpty());
  }

  @Override
  public void initialize(Path source, GitRemote remote) {
    synchronized (GitTestingCheckout.lock(source)) {
      final String commit = new InitialCommit(source).create();
      if (!list(source, remote).emptyRemote()) {
        throw new IllegalArgumentException("The repository is no longer empty. "
            + "Review the remote branches and choose a testing branch.");
      }
      new GitPublication(source, remote).create(Map.of(
          HEADS + "main", commit, HEADS + "test", commit));
    }
  }

  @Override
  public void create(Path source, GitRemote remote, String branch, String commit,
      Set<String> missing) {
    final Map<String, String> updates = new HashMap<>();
    for (final String name : missing) {
      if (!GitRefNames.validBranch(name) || branch.equals(name)) {
        throw new IllegalArgumentException("Choose a valid new branch name.");
      }
      updates.put(HEADS + name, commit);
    }
    final GitPublication git = new GitPublication(source, remote);
    synchronized (GitTestingCheckout.lock(source)) {
      if (!commit.equals(git.fetch(branch)) || !git.read(updates.keySet()).isEmpty()) {
        throw new IllegalArgumentException("Remote branches changed. Review the new list.");
      }
      git.create(updates);
    }
  }
}
