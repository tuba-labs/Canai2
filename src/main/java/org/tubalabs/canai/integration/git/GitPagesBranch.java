package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Isolated orphan history. Never check out remote files or stage a source or data directory. */
@Component
final class GitPagesBranch implements PagesBranch {
  private static final String BRANCH = "refs/heads/" + NAME;
  private static final String ATTEMPT = "refs/canai/blog-attempt";

  @Override
  public void publish(Path directory, GitRemote remote, String message, Map<String, byte[]> files)
      throws IOException {
    final RepositoryFiles storage = new RepositoryFiles(directory.getParent());
    if (!storage.directory(directory)) {
      Files.createDirectory(directory);
      run(directory, "init", "--initial-branch=" + NAME).require("Initialize blog");
    }
    storage.requireDirectory(directory.resolve(".git"));
    final Optional<String> parent = head(directory, remote);
    if (!parent.equals(GitTicketCli.ref(directory, BRANCH))) {
      throw new GitCheckoutException("Review the existing or diverged gh-pages branch.");
    }
    run(directory, "read-tree", parent.orElse("--empty")).require("Prepare blog index");
    stage(directory, files);
    final String tree = run(directory, "write-tree").require("Build blog tree");
    final List<String> command = new ArrayList<>(List.of("-c", "user.name=Canai", "-c",
        "user.email=canai@localhost", "commit-tree", tree, "-m", message));
    parent.ifPresent(value -> command.addAll(List.of("-p", value)));
    final String commit = run(directory, command.toArray(String[]::new)).require("Commit blog");
    run(directory, "update-ref", ATTEMPT, commit).require("Record blog attempt");
    remote.run(directory, List.of("push", "--no-follow-tags", "--recurse-submodules=no", "--",
        remote.url(), commit + ":" + BRANCH), "Publish development blog");
    if (!published(directory, remote, message)) {
      throw new GitCheckoutException("Cannot confirm gh-pages publication.");
    }
  }

  private static void stage(Path directory, Map<String, byte[]> files) throws IOException {
    final List<String> arguments = new ArrayList<>(List.of("-c", "core.autocrlf=false",
        "add", "-f", "--"));
    for (final Map.Entry<String, byte[]> file : files.entrySet()) {
      final String name = file.getKey();
      if (!name.matches("index\\.html|blog\\.css|\\.nojekyll|CA-[A-Z0-9-]+"
          + "(-details)?\\.(html|png)")) {
        throw new IOException("Unexpected blog asset.");
      }
      final Path path = directory.resolve(name);
      Files.deleteIfExists(path);
      Files.write(path, file.getValue(), java.nio.file.StandardOpenOption.CREATE_NEW);
      arguments.add(name);
    }
    run(directory, arguments.toArray(String[]::new)).require("Stage generated blog files");
  }

  @Override
  public boolean published(Path directory, GitRemote remote, String message) throws IOException {
    final RepositoryFiles storage = new RepositoryFiles(directory.getParent());
    if (!storage.directory(directory.resolve(".git"))) {
      return false;
    }
    final Optional<String> attempt = GitTicketCli.ref(directory, ATTEMPT);
    if (attempt.isEmpty() || !run(directory, "log", "-1", "--format=%s", ATTEMPT)
        .require("Read blog attempt").equals(message) || !attempt.equals(head(directory, remote))) {
      return false;
    }
    run(directory, "update-ref", BRANCH, attempt.orElseThrow()).require("Confirm blog head");
    return true;
  }

  private static Optional<String> head(Path directory, GitRemote remote) {
    final String result = remote.run(directory, List.of("ls-remote", "--refs", "--",
        remote.url(), BRANCH), "Check gh-pages");
    if (result.isBlank()) {
      return Optional.empty();
    }
    final String[] fields = result.split("\\t");
    if (fields.length != 2 || !BRANCH.equals(fields[1]) || !MergeRefs.validCommit(fields[0])) {
      throw new GitCheckoutException("Invalid gh-pages reference.");
    }
    return Optional.of(fields[0]);
  }
}
