package org.tubalabs.canai.integration.ai;

import lombok.Getter;
import lombok.experimental.Accessors;

/** Exit status is safe for ticket history. The adapter message may contain a log path. */
@Getter
@Accessors(fluent = true)
public final class AgentExitException extends AgentException {
  private final int exitCode;

  public AgentExitException(int exitCode, String message) {
    super(message);
    this.exitCode = exitCode;
  }
}
