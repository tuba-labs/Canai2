package org.tubalabs.canai.app.agent;

/** No terminal result delivered to this application. Keep the ticket lease reserved. */
public final class RunDetached extends RuntimeException {
  public RunDetached() {
    super("Agent run still reserved.");
  }
}
