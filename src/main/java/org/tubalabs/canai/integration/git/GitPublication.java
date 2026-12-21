package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.tubalabs.canai.integration.git.LocalGitCommand.Result;

/** Only publish verified objects from the board, never from an agent-controlled remote. */
record GitPublication(Path board, GitRemote remote) {
  String fetch(String branch) {
    if (!GitRefNames.validBranch(branch)) {
      throw new GitCheckoutException("Invalid branch.");
    }
    final String ref = "refs/remotes/origin/" + branch;
    remote.run(board, List.of("fetch", "--no-tags", "--no-recurse-submodules",
        "--no-write-fetch-head", "--", remote.url(), "+refs/heads/" + branch + ":" + ref),
        "Fetch " + branch);
    return run(board, "rev-parse", "--verify", ref + "^{commit}").require("Read fetched head");
  }

  void advance(MergeRefs refs, String result) {
    advance(refs.targetBranch(), refs.target(), result, refs.tag().isEmpty());
  }

  void advance(String targetBranch, String parent, String result, boolean acceptDescendant) {
    final String branch = "refs/heads/" + targetBranch;
    final String current;
    try {
      current = read(Set.of(branch)).get(branch);
    } catch (final GitCheckoutException e) {
      throw GitFailure.REMOTE_READ_FAILED.causedBy(e, parent, null);
    }
    if (!result.equals(current)) {
      if (current == null) {
        throw GitFailure.TARGET_MISSING.mismatch(parent, null);
      }
      if (!parent.equals(current)) {
        // A previous push may have succeeded just before the worker stopped.
        if (acceptDescendant && includesResult(targetBranch, parent, current, result)) {
          return;
        }
        throw GitFailure.TARGET_CHANGED.mismatch(parent, current);
      }
      if (!publish(branch, parent, result, acceptDescendant)) {
        return;
      }
    }
    try {
      run(board, "update-ref", "refs/remotes/origin/" + targetBranch, result)
          .require("Record the verified remote head");
    } catch (final GitCheckoutException e) {
      throw GitFailure.TRACKING_UPDATE_FAILED.causedBy(e, result, null);
    }
  }

  private boolean includesResult(String targetBranch, String parent, String current,
      String result) {
    try {
      final String tip = fetch(targetBranch);
      final Result ancestry = run(board, "merge-base", "--is-ancestor", result, tip);
      if (ancestry.exit() != 1) {
        ancestry.require("Check previous publication");
      }
      return ancestry.ok();
    } catch (final GitCheckoutException e) {
      throw GitFailure.TARGET_CHANGED.causedBy(e, parent, current);
    }
  }

  /** A descendant is already recorded by fetch. Never move that tracking ref backwards. */
  private boolean publish(String branch, String parent, String result, boolean acceptDescendant) {
    GitCheckoutException failure = null;
    try {
      push(Map.of(branch, result), Map.of(branch, parent));
    } catch (final GitCheckoutException e) {
      if (Thread.currentThread().isInterrupted()) {
        throw GitFailure.PUSH_FAILED.causedBy(e, result, null);
      }
      failure = e;
    }
    final String observed;
    try {
      observed = read(Set.of(branch)).get(branch);
    } catch (final GitCheckoutException unavailable) {
      if (failure != null) {
        failure.addSuppressed(unavailable);
        throw GitFailure.PUSH_FAILED.causedBy(failure, result, null);
      }
      throw GitFailure.PUBLICATION_UNCONFIRMED.causedBy(unavailable, result, null);
    }
    if (result.equals(observed)) {
      return true;
    }
    if (acceptDescendant && observed != null && !parent.equals(observed)) {
      try {
        if (includesResult(branch.substring("refs/heads/".length()), parent, observed, result)) {
          return false;
        }
      } catch (final GitOperationException unknown) {
        if (failure != null) {
          failure.addSuppressed(unknown);
          throw GitFailure.TARGET_CHANGED_DURING_PUSH.causedBy(failure, parent, observed);
        }
        throw GitFailure.PUBLICATION_UNCONFIRMED.causedBy(unknown, result, observed);
      }
      throw GitFailure.TARGET_CHANGED.mismatch(parent, observed);
    }
    if (failure != null) {
      throw GitFailure.PUSH_FAILED.causedBy(failure, result, observed);
    }
    throw GitFailure.PUBLICATION_UNCONFIRMED.mismatch(result, observed);
  }

  void tag(MergeRefs refs) {
    final String branch = "refs/heads/" + refs.targetBranch();
    final String tag = "refs/tags/" + refs.tag().orElseThrow();
    final Map<String, String> expected = Map.of(branch, refs.source(), tag, refs.source(),
        tag + "-source", refs.source());
    final Map<String, String> current = read(expected.keySet());
    if (current.equals(expected)) {
      return;
    }
    if (!current.equals(Map.of(branch, refs.source()))) {
      throw new GitCheckoutException("Check the deployed revision and release tags.");
    }
    push(Map.of(tag, refs.source(), tag + "-source", refs.source()), current);
    confirm(expected);
  }

  /** Empty expected refs require every destination to be absent, even for fast-forwards. */
  void create(Map<String, String> branches) {
    if (branches.isEmpty()) {
      throw new IllegalArgumentException("Choose at least one branch to create.");
    }
    final String receipt = push(branches, Map.of());
    if (receipt.lines().filter(line -> line.startsWith("*\t")).count() != branches.size()) {
      throw new IllegalArgumentException("A branch already exists. Review the remote list.");
    }
    confirm(branches);
  }

  private void confirm(Map<String, String> expected) {
    if (!read(expected.keySet()).equals(expected)) {
      throw new GitCheckoutException("Could not confirm the published revision.");
    }
  }

  private String push(Map<String, String> changes, Map<String, String> current) {
    final List<String> push = new ArrayList<>(List.of("push", "--atomic", "--no-follow-tags",
        "--recurse-submodules=no"));
    if (current.isEmpty()) {
      push.add("--porcelain");
    }
    changes.keySet().forEach(ref ->
        push.add("--force-with-lease=" + ref + ":" + current.getOrDefault(ref, "")));
    push.add("--");
    push.add(remote.url());
    changes.forEach((ref, commit) -> push.add(commit + ":" + ref));
    return remote.run(board, push, "Publish verified changes");
  }

  Map<String, String> read(Set<String> expected) {
    final List<String> args = new ArrayList<>(List.of("ls-remote", "--refs", "--", remote.url()));
    args.addAll(expected);
    final Map<String, String> actual = new HashMap<>();
    for (final String line : remote.run(board, args, "Read remote refs").lines().toList()) {
      final String[] parts = line.split("\\t", 2);
      if (parts.length == 2 && expected.contains(parts[1]) && MergeRefs.validCommit(parts[0])) {
        actual.put(parts[1], parts[0]);
      }
    }
    return actual;
  }
}
