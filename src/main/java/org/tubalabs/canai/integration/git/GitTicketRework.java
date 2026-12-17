package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.nio.file.Path;
import java.util.Optional;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;
import org.tubalabs.canai.integration.git.LocalGitCommand.Result;

/** Pin one testing revision per failed source, including across interviews and worker restarts. */
record GitTicketRework(Path board, Checkout checkout, MergeRefs previous) {
  Checkout prepare(String testingCommit) {
    final Path directory = checkout.directory();
    if (!MergeRefs.validCommit(testingCommit) || previous.tag().isPresent()
        || !previous.sourceBranch().equals(checkout.branch())) {
      throw new GitCheckoutException("The ticket merge inputs changed.");
    }
    run(directory, "merge-base", "--is-ancestor", previous.source(), checkout.head())
        .require("Verify the previous implementation");
    final String ref = "refs/canai/rework/" + previous.source();
    final String target = GitTicketCli.ref(directory, ref)
        .orElseGet(() -> pin(directory, ref, testingCommit));
    final Optional<String> pending = GitTicketCli.ref(directory, "MERGE_HEAD");
    if (pending.isPresent()) {
      if (!pending.get().equals(target) || !checkout.head().equals(previous.source())) {
        throw new GitCheckoutException("A different merge is pending in the ticket checkout.");
      }
    } else if (!includes(directory, target, checkout.head())) {
      requireCleanSource(directory);
      final Result merge = run(directory, "merge", "--no-commit", "--no-ff", target);
      if (!merge.ok() && run(directory, "ls-files", "-u").require("Read conflicts").isEmpty()) {
        merge.require("Bring testing into the ticket branch");
      }
    }
    return new Checkout(directory, checkout.branch(), checkout.head(), checkout.base(),
        Optional.of(target));
  }

  private String pin(Path directory, String ref, String testingCommit) {
    requireCleanSource(directory);
    if (includes(board, previous.source(), testingCommit)) {
      throw new GitCheckoutException("The ticket is already part of testing.");
    }
    run(directory, "fetch", "--no-tags", "--no-recurse-submodules", "--no-write-fetch-head",
        "--", board.toString(), testingCommit + ":" + ref).require("Pin testing for rework");
    return testingCommit;
  }

  private static boolean includes(Path directory, String commit, String head) {
    final Result result = run(directory, "merge-base", "--is-ancestor", commit, head);
    if (result.exit() != 1) {
      result.require("Check the merge history");
    }
    return result.ok();
  }

  private void requireCleanSource(Path directory) {
    if (!checkout.head().equals(previous.source())
        || !run(directory, "status", "--porcelain").require("Inspect ticket changes").isEmpty()
        || GitTicketCli.ref(board, "refs/heads/" + checkout.branch())
            .filter(previous.source()::equals).isEmpty()) {
      throw new GitCheckoutException("The ticket checkout changed before rework.");
    }
  }
}
