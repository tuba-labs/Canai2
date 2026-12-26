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
                         String source, String commit, Set<String> missing, boolean initialize) {

  static BranchPlan initial(BoardBranches previous) {
    return new BranchPlan(UUID.randomUUID(), previous, "test", "main", "",
        Set.of("main", "test"), true);
  }

  static BranchPlan review(BoardBranches previous, Map<String, String> heads, String testing,
      String source) {
    final BoardBranches pair = new BoardBranches(Optional.of(testing));
    final Set<String> missing = List.of(testing).stream()
        .filter(name -> !heads.containsKey(name)).collect(Collectors.toUnmodifiableSet());
    if (!missing.isEmpty() && !heads.containsKey(source)) {
      throw new UnavailableSource();
    }
    return new BranchPlan(UUID.randomUUID(), previous, pair.testingBranch().orElseThrow(),
        source, heads.getOrDefault(source, ""), missing, false);
  }

  public static final class UnavailableSource extends IllegalArgumentException {
    private UnavailableSource() {
      super("Choose an available source branch.");
    }
  }

  void verify(Map<String, String> heads) {
    if (missing.stream().anyMatch(heads::containsKey)) {
      throw new IllegalArgumentException("A branch you planned to create now exists. "
          + "Review the list to use it or choose another name.");
    }
    if (!missing.isEmpty() && !commit.equals(heads.get(source))
        || !missing.contains(testing) && !heads.containsKey(testing)) {
      throw new IllegalArgumentException("Remote branches changed. Review the new list.");
    }
  }
}
