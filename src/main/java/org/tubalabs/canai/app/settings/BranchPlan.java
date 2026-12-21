package org.tubalabs.canai.app.settings;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.BoardBranches;

/** The exact creation request shown to the operator, retained only until confirmation. */
public record BranchPlan(UUID confirmation, BoardBranches previous, String testing,
                         String deployment, String source, String commit, Set<String> missing) {

  static BranchPlan review(BoardBranches previous, Map<String, String> heads, String testing,
      String deployment, String source) {
    final BoardBranches pair = new BoardBranches(Optional.of(testing), Optional.of(deployment));
    final Set<String> missing = List.of(testing, deployment).stream()
        .filter(name -> !heads.containsKey(name)).collect(Collectors.toUnmodifiableSet());
    if (!missing.isEmpty() && !heads.containsKey(source)) {
      throw new IllegalArgumentException("Choose an available source branch.");
    }
    return new BranchPlan(UUID.randomUUID(), previous, pair.testingBranch().orElseThrow(),
        pair.deploymentBranch().orElseThrow(), source, heads.getOrDefault(source, ""), missing);
  }

  void verify(Map<String, String> heads) {
    if (missing.stream().anyMatch(heads::containsKey)) {
      throw new IllegalArgumentException("A branch you planned to create now exists. "
          + "Review the list to use it or choose another name.");
    }
    if (!missing.isEmpty() && !commit.equals(heads.get(source))
        || !missing.contains(testing) && !heads.containsKey(testing)
        || !missing.contains(deployment) && !heads.containsKey(deployment)) {
      throw new IllegalArgumentException("Remote branches changed. Review the new list.");
    }
  }
}
