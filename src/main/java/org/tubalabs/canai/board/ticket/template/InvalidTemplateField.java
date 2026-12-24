package org.tubalabs.canai.board.ticket.template;

import lombok.Getter;

/** Identifies a correctable value independently of the wording shown to the user. */
@Getter
public final class InvalidTemplateField extends IllegalArgumentException {
  private final String field;

  public InvalidTemplateField(String field, String message) {
    this(field, message, null);
  }

  public InvalidTemplateField(String field, String message, IllegalArgumentException cause) {
    super(message, cause);
    this.field = field;
  }
}
