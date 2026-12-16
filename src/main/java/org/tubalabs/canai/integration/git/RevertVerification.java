package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.tubalabs.canai.integration.git.LocalGitCommand.Result;
import org.tubalabs.canai.tools.CanaiDirectory;

/** Reverse each published merge against its first parent, newest first, retaining other work. */
record RevertVerification(Path repository, MergeRefs refs, List<String> commits) {
  void prepare() {
    final String tree = inverse(new HashSet<>());
    run(repository, "read-tree", "-m", "-u", "HEAD", tree).require("Stage the ticket revert");
  }

  void check(String head) {
    if (!MergeRefs.validCommit(head) || !refs.target().equals(
        run(repository, "show", "-s", "--format=%P", head).require("Check revert parent"))) {
      throw new GitCheckoutException("Unexpected revert history.");
    }
    final Set<String> conflicts = new HashSet<>();
    final String expected = inverse(conflicts);
    final String changed = run(repository, "diff", "--name-only", "--no-renames", "-z",
        expected, head, "--").require("Compare the revert");
    if (!changed.isEmpty() && !conflicts.containsAll(Arrays.asList(changed.split("\0")))) {
      throw new GitCheckoutException("Unexpected changes outside the revert conflict set.");
    }
    if (run(repository, "diff", "--name-only", refs.target(), head).require("Read revert").isEmpty()
        || !run(repository, "diff", "--name-only", refs.target(), head, "--",
            ":(icase)" + CanaiDirectory.NAME).require("Check board data").isEmpty()) {
      throw new GitCheckoutException("Missing revert or changed board data.");
    }
    run(repository, "-c", "core.whitespace=-trailing-space,-space-before-tab", "diff", "--check",
        refs.target(), head).require("Check revert conflict resolutions");
  }

  private String inverse(Set<String> conflicts) {
    if (refs.tag().isPresent() || commits.isEmpty() || !refs.source().equals(commits.getFirst())) {
      throw new GitCheckoutException("Missing ticket merge history.");
    }
    String tree = refs.target();
    for (final String commit : commits) {
      if (!MergeRefs.validCommit(commit)) {
        throw new GitCheckoutException("Invalid ticket merge commit.");
      }
      run(repository, "merge-base", "--is-ancestor", commit, refs.target())
          .require("Verify ticket was merged into testing");
      final Result result = run(repository, "merge-tree", "--write-tree", "--name-only",
          "--no-messages", "-z", "--merge-base=" + commit, tree, commit + "^1");
      if (result.exit() != 1) {
        result.require("Compute the inverse ticket changes");
      }
      final List<String> parts = Arrays.asList(result.output().split("\0"));
      if (parts.isEmpty() || !MergeRefs.validCommit(parts.getFirst())) {
        throw new GitCheckoutException("Could not compute a revert tree.");
      }
      tree = parts.getFirst();
      conflicts.addAll(parts.subList(1, parts.size()));
    }
    return tree;
  }
}
