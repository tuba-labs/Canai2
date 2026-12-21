package org.tubalabs.canai.app.restart;

public final class RestartPendingException extends RuntimeException {
  public RestartPendingException() {
    super("Restart pending. New AI requests are paused. Try again when Canai is ready.");
  }
}
