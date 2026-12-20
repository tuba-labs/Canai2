package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.exact;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.tubalabs.canai.integration.git.GitMerges.Membership;
import org.tubalabs.canai.integration.git.GitMerges.Membership.Status;
import org.tubalabs.canai.integration.git.LocalGitCommand.Result;

/** Replay the prerequisite against a descendant, without touching the checkout. */
record GitDependencyChange(Path repository, String before, String verified) {
  Membership at(String tip) {
    if (tip.equals(verified)) {
      return Membership.RETAINED;
    }
    final Result replay = run(repository, "merge-tree", "--write-tree", "--name-only",
        "--no-messages", "-z", "--merge-base=" + before, tip, verified);
    if (replay.exit() != 1) {
      replay.require("Check for reversed changes");
    }
    final List<String> result = Arrays.asList(replay.output().split("\0"));
    if (!MergeRefs.validCommit(result.getFirst()) || !replay.ok() && result.size() < 2) {
      return Membership.FAILED;
    }
    final Set<String> differences = paths(tip, result.getFirst());
    if (replay.ok() && differences.isEmpty()) {
      return Membership.RETAINED;
    }
    // Synthetic conflict blobs on surviving files are normal overlapping development.
    final List<String> conflicts = result.subList(1, result.size());
    differences.addAll(conflicts);
    final Set<String> edited = paths(verified, tip, "--diff-filter=M");
    edited.retainAll(differences);
    if (!edited.isEmpty() && emptied(tip, edited)) {
      return Membership.MISSING;
    }
    differences.removeIf(path -> conflicts.contains(path) && edited.contains(path));
    if (differences.isEmpty()) {
      return Membership.RETAINED;
    }
    return resolve(tip, differences, conflicts);
  }

  private Membership resolve(String tip, Set<String> differences, List<String> conflicts) {
    final Set<String> scope = paths(before, verified);
    final Set<String> changed = paths(before, tip);
    final GitRelocation moves = new GitRelocation(repository, before, verified, tip);
    boolean review = false;
    for (final String path : differences) {
      final GitRelocation.Match move = moves.find(path);
      scope.addAll(move.destinations());
      if (move.exact()) {
        continue;
      }
      // No replacement and a restored baseline (including disappearance of an
      // introduced file) is a rollback even when other paths have conflicts.
      if (move.destinations().isEmpty() && (!changed.contains(path) || conflicts.isEmpty())) {
        return Membership.MISSING;
      }
      review = true;
    }
    if (!review) {
      return Membership.RETAINED;
    }
    scope.addAll(differences);
    scope.retainAll(paths(verified, tip));
    if (scope.isEmpty()) {
      return Membership.FAILED;
    }
    // Full blob IDs and modes bind the decision to every changed prerequisite path
    // and replacement. No tip ID or unrelated file enters the reusable comparison.
    final String diff = diff(verified, tip, scope);
    if (diff.isBlank()) {
      return Membership.FAILED;
    }
    return new Membership(Status.AMBIGUOUS, String.join("\n", scope), diff);
  }

  private String diff(String from, String to, Set<String> scope) {
    final List<String> args = new ArrayList<>(List.of("--literal-pathspecs", "diff",
        "--no-ext-diff", "--no-textconv", "--no-color", "--full-index", "--no-renames",
        from, to, "--"));
    args.addAll(scope);
    return exact(repository, args.toArray(String[]::new));
  }

  private boolean emptied(String tip, Set<String> paths) {
    final List<String> args = new ArrayList<>(List.of("--literal-pathspecs", "ls-tree",
        "--format=%(objectsize)", tip, "--"));
    args.addAll(paths);
    return exact(repository, args.toArray(String[]::new)).lines().anyMatch("0"::equals);
  }

  private Set<String> paths(String from, String to, String... filters) {
    final List<String> args = new ArrayList<>(List.of("diff", "--no-renames", "--name-only", "-z"));
    args.addAll(List.of(filters));
    args.addAll(List.of(from, to, "--"));
    final String names = exact(repository, args.toArray(String[]::new));
    return names.isEmpty() ? new TreeSet<>() : new TreeSet<>(Arrays.asList(names.split("\0")));
  }
}
