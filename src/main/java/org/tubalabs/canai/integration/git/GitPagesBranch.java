package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Isolated orphan history. Never check out remote files or stage a source or data directory. */
@Component
final class GitPagesBranch implements PagesBranch {
  private static final String INITIAL = "Initialize integrated development log";
  private static final String REQUESTED = "refs/canai/website-requested";

  @Override
  public void initialize(Path directory, GitRemote remote, Map<String, byte[]> empty,
      boolean hasPosts) throws IOException {
    prepare(directory);
    final Target target = Target.INTEGRATED;
    if (GitTicketCli.ref(directory, target.ref).isPresent()) {
      verifiedHead(directory, remote, target);
      return;
    }
    if (published(directory, remote, target, INITIAL)) {
      return;
    }
    verifiedHead(directory, remote, target);
    if (hasPosts) {
      // Explicit opt-in copies only the last confirmed generated tree, never a remote checkout.
      final String tree = verifiedHead(directory, remote, Target.STANDALONE)
          .orElseThrow(() -> new GitCheckoutException("Restore the standalone blog history."));
      run(directory, "read-tree", tree).require("Prepare existing posts");
    } else {
      run(directory, "read-tree", "--empty").require("Prepare empty blog");
      stage(directory, empty);
    }
    push(directory, remote, target, INITIAL, Optional.empty());
  }

  private static void prepare(Path directory) throws IOException {
    final RepositoryFiles storage = new RepositoryFiles(directory.getParent().getParent());
    storage.createDirectories(directory);
    if (!storage.directory(directory.resolve(".git"))) {
      run(directory, "init", "--initial-branch=gh-pages").require("Initialize blog");
      storage.requireDirectory(directory.resolve(".git"));
    }
  }

  @Override
  public void publish(Path directory, GitRemote remote, Target target, String message,
      Map<String, byte[]> files) throws IOException {
    prepare(directory);
    final Optional<String> parent = verifiedHead(directory, remote, target);
    if (parent.isEmpty() && target == Target.INTEGRATED) {
      throw new GitCheckoutException("Initialize canai-blog before publishing.");
    }
    run(directory, "read-tree", parent.orElse("--empty")).require("Prepare blog index");
    stage(directory, files);
    push(directory, remote, target, message, parent);
  }

  private void push(Path directory, GitRemote remote, Target target, String message,
      Optional<String> parent) throws IOException {
    final String tree = run(directory, "write-tree").require("Build blog tree");
    final String commit = commit(directory, tree, message, parent);
    run(directory, "update-ref", target.attempt, commit).require("Record blog attempt");
    push(directory, remote, target, commit);
    if (!published(directory, remote, target, message)) {
      throw new GitCheckoutException("Cannot confirm publication to " + target.ref);
    }
  }

  static String commit(Path directory, String tree, String message, Optional<String> parent) {
    final List<String> command = new ArrayList<>(List.of("-c", "user.name=Canai", "-c",
        "user.email=canai@localhost", "commit-tree", tree, "-m", message));
    parent.ifPresent(value -> command.addAll(List.of("-p", value)));
    return run(directory, command.toArray(String[]::new)).require("Commit blog");
  }

  static void push(Path directory, GitRemote remote, Target target, String commit) {
    remote.run(directory, List.of("push", "--no-follow-tags", "--recurse-submodules=no", "--",
        remote.url(), commit + ":" + target.ref), "Publish development blog");
  }

  private static void stage(Path directory, Map<String, byte[]> files) throws IOException {
    final RepositoryFiles storage = new RepositoryFiles(directory);
    final Set<String> publishedFindings = publishedFindings(directory, files.keySet());
    final List<String> arguments = new ArrayList<>(List.of("-c", "core.autocrlf=false",
        "add", "-f", "--"));
    for (final Map.Entry<String, byte[]> file : files.entrySet()) {
      final String name = file.getKey();
      if (!asset(name)) {
        throw new IOException("Unexpected blog asset.");
      }
      if (publishedFindings.contains(name)) {
        continue;
      }
      final Path path = directory.resolve(name);
      storage.createDirectories(path.getParent());
      if (storage.regular(path)) {
        Files.delete(path);
      }
      Files.write(path, file.getValue(), java.nio.file.StandardOpenOption.CREATE_NEW);
      arguments.add(name);
    }
    run(directory, arguments.toArray(String[]::new)).require("Stage generated blog files");
  }

  // Index renders include every accepted finding. Keep the original page for each immutable post.
  private static Set<String> publishedFindings(Path directory, Set<String> names) {
    if (names.stream().noneMatch(name -> name.startsWith("dream-"))) {
      return Set.of();
    }
    return run(directory, "ls-files", "--", "dream-*.html").require("List published findings")
        .lines().collect(Collectors.toSet());
  }

  private static boolean asset(String name) {
    return name.matches("index\\.html|blog\\.css|\\.nojekyll|articles\\.json"
        + "|dream-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}\\.html"
        + "|(?:20[0-9]{2}/(?:0[1-9]|1[0-2])/)?CA-[0-9]{6}-[A-Z2-9]{6}"
        + "(?:-details\\.html|\\.html|-[0-9]+-[0-9]+\\.png)");
  }

  @Override
  public boolean published(Path directory, GitRemote remote, Target target, String message)
      throws IOException {
    final RepositoryFiles storage = new RepositoryFiles(directory.getParent().getParent());
    if (!storage.directory(directory.resolve(".git"))) {
      return false;
    }
    final Optional<String> attempt = GitTicketCli.ref(directory, target.attempt);
    if (attempt.isEmpty() || !run(directory, "log", "-1", "--format=%s", target.attempt)
        .require("Read blog attempt").equals(message)
        || !attempt.equals(head(directory, remote, target))) {
      return false;
    }
    run(directory, "update-ref", target.ref, attempt.orElseThrow()).require("Confirm blog head");
    return true;
  }

  @Override
  public Optional<String> pendingBuild(Path directory) {
    final Optional<String> current = GitTicketCli.ref(directory, Target.INTEGRATED.ref);
    return current.equals(GitTicketCli.ref(directory, REQUESTED)) ? Optional.empty() : current;
  }

  @Override
  public void requested(Path directory, String commit) {
    run(directory, "update-ref", REQUESTED, commit).require("Record website request");
  }

  static Optional<String> verifiedHead(Path directory, GitRemote remote, Target target) {
    final Optional<String> parent = head(directory, remote, target);
    if (!parent.equals(GitTicketCli.ref(directory, target.ref))) {
      throw new GitCheckoutException("Review the existing or diverged " + target.ref + ".");
    }
    return parent;
  }

  static Optional<String> head(Path directory, GitRemote remote, Target target) {
    final String result = remote.run(directory, List.of("ls-remote", "--refs", "--",
        remote.url(), target.ref), "Check blog branch");
    if (result.isBlank()) {
      return Optional.empty();
    }
    final String[] fields = result.split("\\t");
    if (fields.length != 2 || !target.ref.equals(fields[1])
        || !MergeRefs.validCommit(fields[0])) {
      throw new GitCheckoutException("Invalid blog reference.");
    }
    return Optional.of(fields[0]);
  }
}
