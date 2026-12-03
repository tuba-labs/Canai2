package org.tubalabs.canai.integration.ai.prompts.contract;

/** A supplied reply cannot be applied using its originating prompt's contract. */
public final class InvalidPromptReplyException extends IllegalArgumentException {
  InvalidPromptReplyException(String message) {
    super(message);
  }

  InvalidPromptReplyException(String message, Throwable cause) {
    super(message, cause);
  }
}
