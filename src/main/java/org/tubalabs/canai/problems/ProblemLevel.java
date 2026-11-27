package org.tubalabs.canai.problems;

public enum ProblemLevel {
  /**
   * Stops processing, automation and everything else until solved
   */
  CRITICAL,
  /**
   * Shows up as a warning in board user has to ack
   */
  WARN
}
