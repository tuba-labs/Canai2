package org.tubalabs.canai.integration.git;

import lombok.Getter;
import lombok.experimental.Accessors;

@Getter
@Accessors(fluent = true)
public final class GitCommandException extends GitCheckoutException {
  private final String action;
  private final int exit;

  GitCommandException(String action, int exit, String output) {
    super(action + " failed. " + output);
    this.action = action;
    this.exit = exit;
  }
}
