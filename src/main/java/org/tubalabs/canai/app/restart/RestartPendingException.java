package org.tubalabs.canai.app.restart;

public final class RestartPendingException extends RuntimeException {
  public RestartPendingException() {
    super("Restart pending. New AI operations can start after Canai restarts.");
  }
}
