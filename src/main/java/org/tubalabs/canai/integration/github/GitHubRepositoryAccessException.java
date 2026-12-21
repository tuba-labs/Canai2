package org.tubalabs.canai.integration.github;

import lombok.Getter;
import lombok.experimental.Accessors;

@Getter
@Accessors(fluent = true)
public final class GitHubRepositoryAccessException extends GitHubAppException {
  public enum Reason {
    ACCESS, WORKFLOWS, AUTHENTICATION
  }

  private final Reason reason;

  public GitHubRepositoryAccessException(String message) {
    this(message, Reason.ACCESS);
  }

  public GitHubRepositoryAccessException(String message, Reason reason) {
    super(message);
    this.reason = reason;
  }
}
