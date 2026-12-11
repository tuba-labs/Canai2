package org.tubalabs.canai.app.board.registration;

import lombok.Getter;

@Getter
public final class BoardConnectionFieldException extends IllegalArgumentException {
  public enum Field {
    NAME,
    GIT_URL
  }

  private final Field field;

  BoardConnectionFieldException(Field field, String message) {
    super(message);
    this.field = field;
  }

  BoardConnectionFieldException(Field field, IllegalArgumentException cause) {
    super(cause.getMessage(), cause);
    this.field = field;
  }
}
