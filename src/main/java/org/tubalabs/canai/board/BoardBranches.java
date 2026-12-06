package org.tubalabs.canai.board;

import java.util.Objects;
import java.util.Optional;
import org.tubalabs.canai.integration.git.GitRefNames;

/** The board's Git branches for integration testing and delivery. */
public record BoardBranches(Optional<String> testingBranch, Optional<String> deploymentBranch) {
  public BoardBranches {
    testingBranch = Objects.requireNonNullElse(testingBranch, Optional.empty());
    deploymentBranch = Objects.requireNonNullElse(deploymentBranch, Optional.empty());
    testingBranch.ifPresent(name -> requireName(name, "Testing branch"));
    deploymentBranch.ifPresent(name -> requireName(name, "Deployment branch"));
    if (testingBranch.isPresent() && testingBranch.equals(deploymentBranch)) {
      throw new IllegalArgumentException("Choose different testing and deployment branches.");
    }
  }

  public static BoardBranches unset() {
    return new BoardBranches(Optional.empty(), Optional.empty());
  }

  private static void requireName(String name, String label) {
    if (!GitRefNames.validBranch(name)) {
      throw new IllegalArgumentException(label + " must be a Git branch name.");
    }
  }
}
