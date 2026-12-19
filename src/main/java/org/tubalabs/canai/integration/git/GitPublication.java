package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
    final Map<String, String> expected = Map.of(branch, result);
    final Map<String, String> current = read(expected.keySet());
    if (!current.equals(expected)) {
      if (acceptDescendant && current.containsKey(branch)
          && !parent.equals(current.get(branch))) {
        // A previous push may have succeeded just before the worker stopped.
        final String tip = fetch(targetBranch);
        if (run(board, "merge-base", "--is-ancestor", result, tip).ok()) {
          return;
        }
      }
      if (!current.equals(Map.of(branch, parent))) {
        throw new GitCheckoutException("The target branch changed.");
      }
      push(expected, current);
      confirm(expected);
    }
    run(board, "update-ref", "refs/remotes/origin/" + targetBranch, result)
        .require("Record the verified remote head");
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

  private void confirm(Map<String, String> expected) {
    if (!read(expected.keySet()).equals(expected)) {
      throw new GitCheckoutException("Could not confirm the published revision.");
    }
  }

  private void push(Map<String, String> changes, Map<String, String> current) {
    final List<String> push = new ArrayList<>(List.of("push", "--atomic", "--no-follow-tags",
        "--recurse-submodules=no"));
    changes.keySet().forEach(ref ->
        push.add("--force-with-lease=" + ref + ":" + current.getOrDefault(ref, "")));
    push.add("--");
    push.add(remote.url());
    changes.forEach((ref, commit) -> push.add(commit + ":" + ref));
    remote.run(board, push, "Publish verified changes");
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
