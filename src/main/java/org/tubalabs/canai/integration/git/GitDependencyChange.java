package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.tubalabs.canai.integration.git.LocalGitCommand.Result;

/** Called only for descendants of the verified merge. Never applies changes to a checkout. */
record GitDependencyChange(Path repository, String before, String verified) {
  boolean retainedAt(String tip) {
    if (!MergeRefs.validCommit(before)) {
      throw new GitCheckoutException("Missing prerequisite baseline.");
    }
    if (tip.equals(verified)) {
      return true;
    }
    final Result replay = run(repository, "merge-tree", "--write-tree", "--name-only",
        "--no-messages", "-z", "--merge-base=" + before, tip, verified);
    if (replay.exit() != 1) {
      replay.require("Check for reversed changes");
    }
    final List<String> result = Arrays.asList(replay.output().split("\0"));
    if (!MergeRefs.validCommit(result.getFirst())) {
      throw new GitCheckoutException("Cannot read the prerequisite comparison.");
    }
    final Set<String> differences = paths(tip, result.getFirst(), "--no-renames");
    if (replay.ok()) {
      return differences.isEmpty();
    }

    // Overlapping edits (including add/add) conflict even when the change survived.
    // Exclude synthetic conflict blobs only for edits to surviving files. Deletions
    // and cleanly replayable changes elsewhere need independent review.
    final List<String> conflicts = result.subList(1, result.size());
    if (conflicts.isEmpty()) {
      throw new GitCheckoutException("Cannot identify overlapping changes.");
    }
    differences.removeAll(conflicts);
    final Set<String> edited = paths(verified, tip, "--diff-filter=M");
    if (!differences.isEmpty() || !edited.containsAll(conflicts)) {
      throw new GitCheckoutException("Mixed rollback and overlapping changes. Review the diff.");
    }
    return true;
  }

  private Set<String> paths(String from, String to, String filter) {
    final String names = LocalGitCommand.exact(repository, "diff", filter, "--name-only",
        "-z", from, to, "--");
    return names.isEmpty() ? new HashSet<>() : new HashSet<>(Arrays.asList(names.split("\0")));
  }
}
