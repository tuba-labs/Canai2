package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.exact;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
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
  public Tree tree(Target target) {
    final Path root = target.checkout();
    synchronized (GitTestingCheckout.lock(root)) {
      final String tip = new GitPublication(root, target.remote()).fetch(target.branch());
      final Map<String, Blob> files = new HashMap<>();
      for (final String line : exact(root, "ls-tree", "-rz", tip).split("\0")) {
        if (line.isEmpty()) {
          continue;
        }
        final String[] parts = line.split("\t", 2);
        final String path = parts[1];
        if (path.startsWith(CanaiDirectory.NAME + "/")) {
          continue;
        }
        final String[] info = parts[0].split(" ");
        final Blob blob = new Blob(info[0], info[2]);
        if (path.equalsIgnoreCase("AGENTS.md") && (!path.equals("AGENTS.md") || !blob.regular())
            || path.startsWith("AGENTS.md/")) {
          throw new GitCheckoutException("Check root instruction aliases and links.");
        }
        files.put(path, blob);
      }
      return new Tree(tip, files);
    }
  }

  // An empty bare repository shares only Git objects. No checkout filters, project
  // configuration, implicit AGENTS.md instructions or moving branch refs are involved.
  @Override
  public void prepare(Target target, String revision, Path workspace) throws IOException {
    if (!MergeRefs.validCommit(revision)) {
      throw new GitCheckoutException("Invalid testing revision.");
    }
    final String objects = run(target.checkout(), "rev-parse", "--path-format=absolute",
        "--git-path", "objects").require("Locate testing objects");
    Files.createDirectory(workspace);
    run(workspace, "init", "--bare", "--template=",
        "--object-format=" + (revision.length() == 40 ? "sha1" : "sha256"))
        .require("Prepare read-only repository");
    Files.writeString(workspace.resolve("objects/info/alternates"), objects + "\n");
    run(workspace, "update-ref", "--no-deref", "HEAD", revision).require("Pin testing revision");
    run(workspace, "cat-file", "-e", "HEAD^{tree}").require("Verify testing revision");
  }

  @Override
  public Snapshot read(Target target, Tree tree, Set<String> paths, Set<String> linkTargets) {
    final Path root = target.checkout();
    final Set<String> selected = new HashSet<>(paths);
    for (final String path : linkTargets) {
      references(root, tree, path, selected);
    }
    final Map<String, String> files = new HashMap<>();
    final Map<String, String> modes = new HashMap<>();
    for (final String path : selected) {
      final Blob blob = tree.files().get(path);
      if (blob == null || !blob.regular() || path.matches("(?s).*[\\p{Cntrl}\\\\].*")) {
        throw new GitCheckoutException("Invalid document path.");
      }
      modes.put(path, blob.mode());
      files.put(path, exact(root, "cat-file", "blob", blob.id()));
    }
    return new Snapshot(tree.revision(), files, modes);
  }

  private void references(Path root, Tree tree, String path, Set<String> selected) {
    final String name = path.substring(path.lastIndexOf('/') + 1);
    final LocalGitCommand.Result result = run(root, "grep", "-Ilz", "-F", "-e", name,
        "-e", name.replace(" ", "%20"), tree.revision(), "--", ":(icase)*.md",
        ":(icase)*.markdown", ":(icase)*.mdx");
    if (result.exit() == 1) {
      return;
    }
    final String prefix = tree.revision() + ":";
    for (final String match : result.require("Find incoming links").split("\0")) {
      if (!match.startsWith(prefix)) {
        throw new GitCheckoutException("Invalid link source.");
      }
      final String file = match.substring(prefix.length());
      if (tree.files().containsKey(file) && !file.startsWith(".agents/skills/")
          && !file.startsWith(".codex/skills/")) {
        selected.add(file);
      }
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
