package org.tubalabs.canai.integration.git;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Each entry includes the commit itself and the transitive history of its parents. */
final class CommitGraph {
  private final Map<String, Set<String>> history = new HashMap<>();

  String commit(String... parents) {
    final String id = "%040x".formatted(history.size() + 1);
    final Set<String> ancestors = new HashSet<>();
    ancestors.add(id);
    for (final String parent : parents) {
      ancestors.addAll(ancestors(parent));
    }
    history.put(id, ancestors);
    return id;
  }

  boolean includes(String head, String commit) {
    ancestors(commit);
    return ancestors(head).contains(commit);
  }

  private Set<String> ancestors(String head) {
    if (!history.containsKey(head)) {
      throw new AssertionError("Unscripted commit " + head);
    }
    return history.get(head);
  }

  GitMerges.Membership membership(String head, String before, String verified,
      boolean testing, boolean base) {
    if (!List.of(head, before, verified).stream().allMatch(MergeRefs::validCommit)
        || before.equals(verified)) {
      return GitMerges.Membership.INVALID;
    }
    if (!history.keySet().containsAll(List.of(head, before, verified))) {
      return GitMerges.Membership.UNAVAILABLE;
    }
    if (testing && !includes(verified, before)) {
      return GitMerges.Membership.INVALID;
    }
    if (includes(head, verified)) {
      return GitMerges.Membership.RETAINED;
    }
    final Set<String> common = new HashSet<>(ancestors(head));
    common.retainAll(ancestors(verified));
    if (common.isEmpty()) {
      return GitMerges.Membership.UNAVAILABLE;
    }
    if (!testing && base && !common.contains(head)) {
      return GitMerges.Membership.INVALID;
    }
    return !testing && ancestors(before).containsAll(common)
        ? GitMerges.Membership.OUTDATED : GitMerges.Membership.MISSING;
  }
}
