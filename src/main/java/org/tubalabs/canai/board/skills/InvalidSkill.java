package org.tubalabs.canai.board.skills;

import java.util.Optional;
import lombok.Getter;

@Getter
public class InvalidSkill extends IllegalArgumentException {
  private final Optional<String> field;

  public InvalidSkill(String message) {
    this(message, (Throwable) null);
  }

  public InvalidSkill(String message, Throwable cause) {
    super(message, cause);
    field = Optional.empty();
  }

  InvalidSkill(String field, String message) {
    super(message);
    this.field = Optional.of(field);
  }
}
