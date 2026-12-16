package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.tubalabs.canai.integration.git.LocalGitCommand.Result;
import org.tubalabs.canai.tools.CanaiDirectory;

/** Recompute the merge in the trusted repository. Only conflicts permit a different resolution. */
record MergeVerification(Path board, MergeRefs refs) {
  void check(String head) {
    if (!MergeRefs.validCommit(head)) {
      throw new GitCheckoutException("Invalid merge result.");
    }
    run(board, "merge-base", "--is-ancestor", refs.target(), head)
        .require("Verify previous target history");
    run(board, "merge-base", "--is-ancestor", refs.source(), head)
        .require("Verify inclusion of the source commit");
    if (refs.tag().isPresent()) {
      if (!refs.source().equals(head)) {
        throw new GitCheckoutException("The release must match the exact tested revision.");
      }
      return;
    }
    final Result changes = run(board, "diff", "--quiet", refs.target(), head, "--");
    if (changes.ok()) {
      throw new GitCheckoutException("The merge made no changes to the testing tree.");
    }
    if (changes.exit() != 1) {
      changes.require("Check for testing changes");
    }
    if (!refs.source().equals(run(board, "rev-parse", "refs/heads/" + refs.sourceBranch())
        .require("Read ticket branch"))) {
      throw new GitCheckoutException("The ticket branch changed during the merge.");
    }
    final String parents = run(board, "show", "-s", "--format=%P", head).require("Read parents");
    if (!parents.equals(refs.target() + " " + refs.source())) {
      throw new GitCheckoutException("Unexpected merge parents.");
    }
    final String reserved = ":(icase)" + CanaiDirectory.NAME;
    if (!run(board, "diff", "--name-only", refs.target(), head, "--", reserved)
        .require("Inspect board files").isEmpty()) {
      throw new GitCheckoutException("Merge changed protected board data.");
    }
    verifyTree(head);
  }

  private void verifyTree(String head) {
    final Result merge = run(board, "merge-tree", "--write-tree", "--name-only", "--no-messages",
        "-z", refs.target(), refs.source());
    if (merge.exit() != 0 && merge.exit() != 1) {
      merge.require("Compute expected merge");
    }
    final List<String> paths = Arrays.asList(merge.output().split("\0"));
    if (paths.isEmpty() || !MergeRefs.validCommit(paths.getFirst())) {
      throw new GitCheckoutException("Could not establish the expected merge tree.");
    }
    final String changed = run(board, "diff", "--no-renames", "--name-only", "-z",
        paths.getFirst(), head, "--").require("Compare merge tree");
    if (!changed.isEmpty() && (merge.ok()
        || !paths.subList(1, paths.size()).containsAll(Arrays.asList(changed.split("\0"))))) {
      throw new GitCheckoutException("Merge changed files outside the expected conflict set.");
    }
    if (!merge.ok()) {
      run(board, "-c", "core.whitespace=-trailing-space,-space-before-tab", "diff", "--check",
          refs.target(), head).require("Check conflict resolutions");
    }
  }
}
