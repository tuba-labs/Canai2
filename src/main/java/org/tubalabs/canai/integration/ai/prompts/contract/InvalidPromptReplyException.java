package org.tubalabs.canai.integration.ai.prompts.contract;

import lombok.Getter;
import lombok.experimental.Accessors;

/** A supplied reply cannot be applied using its originating prompt's contract. */
@Getter
@Accessors(fluent = true)
public final class InvalidPromptReplyException extends IllegalArgumentException {
  private final ReplyViolation violation;

  InvalidPromptReplyException(String message, ReplyViolation violation, Throwable cause) {
    super(message, cause);
    this.violation = violation;
  }
}
