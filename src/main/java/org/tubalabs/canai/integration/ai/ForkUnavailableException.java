package org.tubalabs.canai.integration.ai;

/** The provider explicitly rejected the fork before any turn could be submitted. */
public final class ForkUnavailableException extends AgentException {
  public ForkUnavailableException() {
    super("The original conversation is unavailable.");
  }
}
