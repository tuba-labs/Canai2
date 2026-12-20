package org.tubalabs.canai.app.ticket.execution;

/** Fixed, user-facing recovery advice. Never include exception text or command output. */
final class RepairStopped extends RuntimeException {
  RepairStopped(String message) {
    super(message);
  }
}
