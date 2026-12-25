package org.tubalabs.canai.board.investigation;

import org.tubalabs.canai.board.investigation.TurnDbo.Kind;

/** The first chat message records the desired output. Later messages belong to that request. */
public enum InterviewStep {
  SINGLE, SEQUENTIAL, BREAKDOWN, REPLY;

  public Kind output() {
    return switch (this) {
      case SINGLE -> Kind.SINGLE;
      case SEQUENTIAL -> Kind.SEQUENTIAL;
      case BREAKDOWN -> Kind.BREAKDOWN;
      case REPLY -> throw new IllegalStateException("Replies inherit the original output.");
    };
  }

  public boolean startsInterview() {
    return this != REPLY;
  }
}
