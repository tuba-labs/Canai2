package org.tubalabs.canai.board.investigation;

/** The first chat message records the desired output. Later messages belong to that request. */
public enum InterviewStep {
  SINGLE, BREAKDOWN, REPLY;

  public boolean startsInterview() {
    return this != REPLY;
  }
}
