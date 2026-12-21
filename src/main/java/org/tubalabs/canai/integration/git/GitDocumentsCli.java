package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.exact;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.git.GitSkills.Target;
import org.tubalabs.canai.integration.git.SingleFileCommit.FileEdit;
import org.tubalabs.canai.tools.CanaiDirectory;

@Component
final class GitDocumentsCli implements GitDocuments {
  @Override
  public Snapshot read(Target target) {
    final Path root = target.checkout();
    synchronized (GitTestingCheckout.lock(root)) {
      final String tip = new GitPublication(root, target.remote()).fetch(target.branch());
      final Map<String, String> files = new HashMap<>();
      final Map<String, String> modes = new HashMap<>();
      for (final String line : exact(root, "ls-tree", "-rz", tip).split("\0")) {
        if (line.isEmpty()) {
          continue;
        }
        final String[] parts = line.split("\t", 2);
        final String path = parts[1];
        if (path.startsWith(CanaiDirectory.NAME + "/") || path.startsWith(".agents/skills/")
            || path.startsWith(".codex/skills/") || !path.matches("(?is).*\\.(md|markdown|mdx)")) {
          continue;
        }
        final String[] info = parts[0].split(" ");
        if (!info[0].matches("100(644|755)") || path.matches(".*[\\p{Cntrl}\\\\].*")
            || path.equalsIgnoreCase("AGENTS.md") && !path.equals("AGENTS.md")) {
          throw new GitCheckoutException("Check Markdown links, aliases and file names.");
        }
        modes.put(path, info[0]);
        files.put(path, exact(root, "cat-file", "blob", info[2]));
      }
      return new Snapshot(tip, files, modes);
    }
  }

  @Override
  public String publish(Target target, Snapshot reviewed, Map<String, String> changes,
      Supplier<GitRemote> writer) {
    final Path root = target.checkout();
    synchronized (GitTestingCheckout.lock(root)) {
      final String parent = new GitPublication(root, target.remote()).fetch(target.branch());
      if (!parent.equals(reviewed.revision())) {
        throw GitFailure.TARGET_CHANGED.mismatch(reviewed.revision(), parent);
      }
      final Map<String, FileEdit> edits = new HashMap<>();
      changes.forEach((path, after) -> {
        if (!reviewed.files().containsKey(path) && !path.equals("AGENTS.md")) {
          throw new GitCheckoutException("Unreviewed document.");
        }
        edits.put(path, new FileEdit(reviewed.modes().getOrDefault(path, "100644"),
            after.isEmpty() ? null : after));
      });
      final String commit = new SingleFileCommit(root, parent).create(edits,
          "Clarify product requirements and repository guidance");
      final Set<String> paths = Arrays.stream(exact(root, "diff-tree", "-r", "--no-renames",
          "--name-only", "--no-commit-id", "-z", parent, commit, "--").split("\0"))
          .collect(Collectors.toSet());
      if (!paths.equals(changes.keySet())) {
        throw new GitCheckoutException("Unexpected document changes.");
      }
      final GitRemote remote = writer.get();
      if (!target.remote().url().equals(remote.url())) {
        throw new GitCheckoutException("Registered repository changed.");
      }
      new GitPublication(root, remote).advance(target.branch(), parent, commit, false);
      return commit;
    }
  }
}
