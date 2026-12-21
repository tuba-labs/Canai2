package org.tubalabs.canai.integration.git;

/** Stable recovery advice, independent of command output or repository contents. */
public final class GitRefreshException extends GitCheckoutException {
  private final boolean interrupted;

  private GitRefreshException(String message, boolean interrupted, Throwable cause) {
    super(message, cause);
    this.interrupted = interrupted;
  }

  static GitRefreshException conflict(Throwable cause) {
    return new GitRefreshException("Resolve conflicting changes before refreshing.", false, cause);
  }

  public static GitRefreshException interrupted(Throwable cause) {
    return new GitRefreshException("Inspect the preserved checkout and ticket journal.", true,
        cause);
  }

  public boolean interrupted() {
    return interrupted;
  }
}
