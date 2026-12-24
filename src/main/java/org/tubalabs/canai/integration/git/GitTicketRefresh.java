package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.GitTicketCli.ref;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Refresh;
import org.tubalabs.canai.integration.git.LocalGitCommand.Result;

/** Prepare and verify the replacement before moving the original or advancing its base. */
record GitTicketRefresh(Path board, Path directory, String branch) {
  void refresh(Refresh request, Runnable restart) {
    final String testing = request.testing();
    if (!MergeRefs.validCommit(testing) || !GitRefNames.validBranch(branch)) {
      throw new GitCheckoutException("Invalid refresh inputs.");
    }
    final String pin = GitRefNames.TICKET_BASES + branch;
    final Optional<String> base = ref(board, pin);
    final Optional<String> published = ref(board, "refs/heads/" + branch);
    final boolean exists = Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS);
    final Optional<String> head = exists ? Optional.of(cleanHead(directory)) : published;
    final GitRefreshSwap swap = new GitRefreshSwap(board, directory, branch, request);
    final Path stage = swap.stage();
    new TicketCheckoutSetup(board, stage, branch, testing, testing).create(Optional.empty());
    if (head.isPresent()) {
      final String commit = head.get();
      final Path previous = exists ? directory : board;
      LocalGitCommand.transfer(stage, "fetch", "--no-tags", "--no-recurse-submodules", "--",
          previous.toString(), commit + ":refs/canai/previous");
      published.ifPresent(saved -> run(stage, "merge-base", "--is-ancestor", saved, commit)
          .require("Check that the ticket branch did not diverge"));
      final Result included = run(stage, "merge-base", "--is-ancestor", commit, testing);
      if (included.exit() == 1) {
        if (request.design()) {
          throw new GitCheckoutException("Preserve and review unexpected design commits first.");
        }
        merge(stage, commit);
      } else {
        included.require("Check the previous implementation");
      }
    }
    final String prepared = cleanHead(stage);
    run(stage, "update-ref", swap.marker(), prepared).require("Mark the prepared checkout");
    if (exists && !head.orElseThrow().equals(cleanHead(directory))
        || !published.equals(ref(board, "refs/heads/" + branch)) || !base.equals(ref(board, pin))) {
      throw new GitCheckoutException("The ticket changed while refreshing.");
    }
    swap.install(exists, base, prepared, restart);
  }

  private static void merge(Path stage, String commit) {
    try {
      run(stage, "merge", "--no-ff", "--no-edit", commit).require("Merge committed work");
    } catch (final GitCommandException failure) {
      if (!run(stage, "ls-files", "-u").require("Read conflicts").isEmpty()) {
        throw GitRefreshException.conflict(failure);
      }
      throw failure;
    }
  }

  static Optional<String> blocker(Path checkout) {
    if (Files.notExists(checkout, LinkOption.NOFOLLOW_LINKS)) {
      return Optional.empty();
    }
    final Path git = checkout.resolve(".git");
    if (!Files.isDirectory(git, LinkOption.NOFOLLOW_LINKS)) {
      return Optional.of("Check the ticket workspace and its Git directory.");
    }
    for (final String operation : List.of("MERGE_HEAD", "REVERT_HEAD", "CHERRY_PICK_HEAD",
        "rebase-apply", "rebase-merge", "sequencer", "index.lock")) {
      if (Files.exists(git.resolve(operation), LinkOption.NOFOLLOW_LINKS)) {
        return Optional.of("Resolve conflicts or finish the current Git operation first.");
      }
    }
    if (!run(checkout, "status", "--porcelain", "--untracked-files=all")
        .require("Inspect ticket changes").isEmpty()) {
      return Optional.of("Commit outstanding changes or resolve conflicts first.");
    }
    return Optional.empty();
  }

  private String cleanHead(Path checkout) {
    blocker(checkout).ifPresent(reason -> {
      throw new GitCheckoutException(reason);
    });
    return GitTicketCli.verifyBranch(checkout, branch);
  }
}
