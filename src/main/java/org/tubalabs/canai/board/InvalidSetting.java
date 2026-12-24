package org.tubalabs.canai.board;

import java.util.Optional;
import lombok.Getter;

/** Identifies the setting that can be corrected without parsing the error message. */
@Getter
public final class InvalidSetting extends IllegalArgumentException {
  private final String field;

  public static Optional<String> fieldOf(Throwable failure) {
    return failure instanceof InvalidSetting invalid
        ? Optional.of(invalid.field) : Optional.empty();
  }

  public InvalidSetting(String field, String message) {
    super(message);
    this.field = field;
  }

  public InvalidSetting(String field, String message, Throwable cause) {
    super(message, cause);
    this.field = field;
  }
}
