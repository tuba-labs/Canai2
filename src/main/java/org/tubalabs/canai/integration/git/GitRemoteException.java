package org.tubalabs.canai.integration.git;

import java.util.Optional;
import lombok.Getter;
import lombok.experimental.Accessors;

@Getter
@Accessors(fluent = true)
public final class GitRemoteException extends GitCheckoutException {
  private final Optional<GitRemoteProblem> problem;

  GitRemoteException(String output) {
    this(GitRemoteProblem.recognize(output));
  }

  private GitRemoteException(Optional<GitRemoteProblem> problem) {
    super(problem.map(GitRemoteProblem::problem).orElse("Git remote operation failed."));
    this.problem = problem;
  }
}
