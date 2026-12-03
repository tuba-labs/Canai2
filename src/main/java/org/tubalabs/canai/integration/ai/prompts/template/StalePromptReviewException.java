package org.tubalabs.canai.integration.ai.prompts.template;

public final class StalePromptReviewException extends RuntimeException {
  StalePromptReviewException() {
    super("This prompt changed after you opened it. Review the current versions and try again.");
  }
}
