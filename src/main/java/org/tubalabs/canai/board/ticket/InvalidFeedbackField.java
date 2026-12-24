package org.tubalabs.canai.board.ticket;

import lombok.Getter;

/** Identifies the part of a feedback submission that needs correction. */
@Getter
public final class InvalidFeedbackField extends IllegalArgumentException {
  private final String field;

  public InvalidFeedbackField(String field, String message) {
    super(message);
    this.field = field;
  }
}
