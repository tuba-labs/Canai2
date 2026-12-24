package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.GitTicketCli.ref;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.tools.RepositoryFiles;

@Component
final class GitWorkspaceCleanupCli implements GitWorkspaceCleanup {
  @Override
  public void discard(Path workspace, String branch) throws IOException {
    if (!Files.isDirectory(workspace, LinkOption.NOFOLLOW_LINKS)) {
      return;
    }
    final RepositoryFiles files = new RepositoryFiles(workspace.getParent());
    if (!workspace.endsWith("workspace") || !files.directory(workspace)
        || !files.directory(workspace.resolve(".git"))
        || ref(workspace, GitTicketCli.BASE).isEmpty()) {
      return;
    }
    GitTicketCli.verifyBranch(workspace, branch);
    RetiredWorkspace.inspect(workspace);
    final RetiredWorkspace retired = new RetiredWorkspace(workspace.getParent(), files);
    retired.move(workspace);
    retired.purge();
  }

  @Override
  public void trim(WorkspacePool pool) throws IOException {
    pool.trim();
  }

  @Override
  public void retire(Path board, Path root, List<Publication> history, WorkspacePool pool)
      throws IOException {
    final RepositoryFiles files = new RepositoryFiles(root);
    final Path workspace = root.resolve("workspace");
    final boolean implementation = files.directory(workspace);
    if (!implementation && history.stream().allMatch(item -> item.merges().isEmpty())) {
      return;
    }
    final MergeRefs latest = history.getLast().refs();
    final Optional<String> base = ref(board, GitRefNames.TICKET_BASES + latest.sourceBranch());
    if (base.isEmpty() || !independent(board) || !branch(board, latest)
        || !ancestor(board, base.orElseThrow(), latest.source())) {
      return;
    }
    for (final Publication item : history) {
      if (!published(board, item)) {
        return;
      }
    }
    final RetiredWorkspace retired = new RetiredWorkspace(root, files);
    if (implementation && independent(workspace)
        && clean(files, workspace, latest.sourceBranch(), latest.source())
        && ref(workspace, GitTicketCli.BASE).equals(base)) {
      if (pool.accepts(board, root)) {
        final String result = history.getLast().result();
        try (final RetiredWorkspace.Stage stage = retired.stage()) {
          Files.move(workspace, stage.tree(), StandardCopyOption.ATOMIC_MOVE);
          final ReusableCheckout checkout = new ReusableCheckout(stage.tree());
          checkout.park(board, latest.source(), result);
          pool.park(stage.tree(), result);
        }
      } else {
        retired.move(workspace);
      }
    }
    for (final Publication item : history) {
      for (final Path merge : item.merges()) {
        retireMerge(files, retired, merge, item);
      }
    }
  }

  private boolean independent(Path board) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(board);
    final Path git = board.resolve(".git");
    files.requireDirectory(git.resolve("objects"));
    return !files.occupied(git.resolve("objects/info/alternates"))
        && !files.occupied(git.resolve("info/grafts"))
        && !files.occupied(git.resolve("shallow")) && !files.occupied(git.resolve("commondir"));
  }

  private boolean published(Path board, Publication item) {
    final MergeRefs refs = item.refs();
    final String remote = "refs/remotes/origin/" + refs.targetBranch();
    return MergeRefs.validCommit(item.result()) && refs.tag().isEmpty()
        && ancestor(board, item.result(), remote)
        && run(board, "show", "-s", "--format=%P", item.result()).require("Read tested parents")
            .equals(refs.target() + " " + refs.source());
  }

  private boolean ancestor(Path board, String commit, String tip) {
    return run(board, "merge-base", "--is-ancestor", commit, tip).ok();
  }

  private boolean branch(Path repository, MergeRefs refs) {
    return ref(repository, "refs/heads/" + refs.sourceBranch()).filter(refs.source()::equals)
        .isPresent();
  }

  private void retireMerge(RepositoryFiles files, RetiredWorkspace retired, Path merge,
      Publication item) throws IOException {
    final MergeRefs refs = item.refs();
    if (!merge.getFileName().toString().equals("merge-" + refs.target())
        || !clean(files, merge, refs.targetBranch(), item.result()) || !branch(merge, refs)) {
      return;
    }
    final Path origin = Path.of(run(merge, "config", "--local", "--get", "remote.origin.url")
        .require("Identify the temporary testing origin"));
    if (!merge.getParent().equals(origin.getParent())
        || !origin.getFileName().toString().matches("[.]testing-[0-9]+")) {
      return;
    }
    // Move the mirror first. If the second rename fails the checkout still identifies the pair.
    if (files.directory(origin)) {
      RetiredWorkspace.inspect(origin);
      if (!mirror(origin, refs)) {
        return;
      }
      retired.move(origin);
    }
    retired.move(merge);
  }

  private boolean mirror(Path origin, MergeRefs refs) {
    return run(origin, "rev-parse", "--is-bare-repository").require("Check mirror").equals("true")
        && run(origin, "config", "--local", "--get", "receive.hideRefs")
            .require("Check mirror protection").equals("refs/")
        && GitTicketCli.verifyBranch(origin, refs.targetBranch()).equals(refs.target())
        && run(origin, "for-each-ref", "--format=%(refname)").require("Check mirror refs")
            .equals("refs/heads/" + refs.targetBranch());
  }

  private boolean clean(RepositoryFiles files, Path path, String branch, String expected)
      throws IOException {
    final Path git = path.resolve(".git");
    files.requireDirectory(git);
    RetiredWorkspace.inspect(path);
    return !files.occupied(git.resolve("worktrees")) && !files.occupied(git.resolve("modules"))
        && !files.occupied(git.resolve("commondir"))
        && Path.of(run(path, "rev-parse", "--show-toplevel").require("Check checkout root"))
            .equals(path)
        && GitTicketCli.verifyBranch(path, branch).equals(expected)
        && GitTicketRefresh.blocker(path).isEmpty()
        && BuildOutput.onlyIgnoredOutput(path)
        && run(path, "ls-files", "-v").require("Check for hidden edits")
            .lines().allMatch(line -> line.startsWith("H "))
        && run(path, "rev-list", "-1", "--all", "--reflog", "--not", "HEAD")
            .require("Check for unpublished commits").isEmpty();
  }

  @Override
  public void purge(Path root) throws IOException {
    new RetiredWorkspace(root, new RepositoryFiles(root)).purge();
  }
}
