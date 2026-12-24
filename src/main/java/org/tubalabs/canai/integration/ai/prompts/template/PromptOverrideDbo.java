package org.tubalabs.canai.integration.ai.prompts.template;

public record PromptOverrideDbo(String text, String reviewedDefault) {
  boolean hasUpdate(String bundled) {
    return !PromptReview.sameText(reviewedDefault, bundled);
  }
}
