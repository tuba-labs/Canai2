package org.tubalabs.canai.board;

import java.util.Objects;
import java.util.Optional;
import org.tubalabs.canai.integration.git.GitRefNames;

/** The board's Git branches for integration testing. */
public record BoardBranches(Optional<String> testingBranch) {
  public BoardBranches {
    testingBranch = Objects.requireNonNullElse(testingBranch, Optional.empty());
    testingBranch.ifPresent(name -> requireName(name, "Testing branch"));
  }

  public static BoardBranches unset() {
    return new BoardBranches(Optional.empty());
  }

  private static void requireName(String name, String label) {
    if (!GitRefNames.validBranch(name) || name.equalsIgnoreCase("canai-reports")
        || name.startsWith("canai-rc/")) {
      throw new InvalidSetting("testingBranch", label + " must be a Git branch name.");
    }
  }
}
