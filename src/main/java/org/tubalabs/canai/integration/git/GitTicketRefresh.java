package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.GitTicketCli.ref;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

/** Prepare and verify the replacement before moving the original or advancing its base. */
record GitTicketRefresh(Path board, Path directory, String branch) {
  void refresh(String testing, boolean design, Runnable restart) {
    if (!MergeRefs.validCommit(testing) || !GitRefNames.validBranch(branch)) {
      throw new GitCheckoutException("Invalid refresh inputs.");
    }
    final String pin = GitRefNames.TICKET_BASES + branch;
    final Optional<String> base = ref(board, pin);
    final Optional<String> published = ref(board, "refs/heads/" + branch);
    final boolean exists = Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS);
    final Optional<String> head = exists ? Optional.of(cleanHead()) : published;
    final UUID attempt = UUID.randomUUID();
    final Path backup = directory.resolveSibling("previous-" + attempt);
    final Path stage = directory.resolveSibling("refresh-" + attempt);
    GitTicketCli.create(board, stage, branch, testing, testing);
    if (head.isPresent()) {
      final String commit = head.get();
      final Path previous = exists ? directory : board;
      run(stage, "fetch", "--no-tags", "--no-recurse-submodules", "--", previous.toString(),
          commit + ":refs/canai/previous").require("Retain the previous ticket commit");
      published.ifPresent(saved -> run(stage, "merge-base", "--is-ancestor", saved, commit)
          .require("Check that the ticket branch did not diverge"));
      if (!run(stage, "merge-base", "--is-ancestor", commit, testing).ok()) {
        if (design) {
          throw new GitCheckoutException("Preserve and review unexpected design commits first.");
        }
        run(stage, "merge", "--no-ff", "--no-edit", commit)
            .require("Resolve conflicting changes in the previous workspace before refreshing");
      }
    }
    if (exists && !head.orElseThrow().equals(cleanHead())
        || !published.equals(ref(board, "refs/heads/" + branch)) || !base.equals(ref(board, pin))) {
      throw new GitCheckoutException("The ticket changed while refreshing.");
    }
    base.ifPresent(old -> run(board, "update-ref", "refs/canai/previous/" + attempt, old)
        .require("Back up the previous base"));
    restart.run();
    try {
      if (exists) {
        Files.move(directory, backup);
      }
      Files.move(stage, directory);
      run(board, "update-ref", pin, testing, base.orElse("0".repeat(testing.length())))
          .require("Advance the ticket base");
    } catch (final IOException e) {
      throw new GitCheckoutException("Inspect the preserved ticket and refresh directories.", e);
    }
  }

  private String cleanHead() {
    if (!run(directory, "status", "--porcelain").require("Inspect ticket changes").isEmpty()
        || ref(directory, "MERGE_HEAD").isPresent()) {
      throw new GitCheckoutException("Commit outstanding changes or resolve conflicts first.");
    }
    return GitTicketCli.verifyBranch(directory, branch);
  }
}
