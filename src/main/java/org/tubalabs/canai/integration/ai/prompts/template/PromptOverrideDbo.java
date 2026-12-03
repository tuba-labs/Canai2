package org.tubalabs.canai.integration.ai.prompts.template;

record PromptOverrideDbo(String text, String reviewedDefault) {
  boolean hasUpdate(String bundled) {
    return !PromptReview.sameText(reviewedDefault, bundled);
  }
}
