package org.tubalabs.canai.app.submission;

import java.util.UUID;
import lombok.Builder;

@Builder(toBuilder = true)
public record PromptWarningDbo(UUID key, String subject, String workflow, long total, int threshold,
                               String breakdown, String categories, String repository,
                               boolean ignored) {
  public String summary() {
    return workflow + " used " + total + " UTF-8 bytes (threshold " + threshold + "). "
        + breakdown + ". Repository context " + repository + ".";
  }

  public String investigation() {
    return "Read-only review of oversized AI submissions for " + subject + ". " + summary()
        + " Affected categories: " + (categories.isEmpty() ? "unavailable" : categories)
        + ". Use the board knowledge tools to examine relevant entries, overlap and category "
        + "instructions. Recommend what to retain, prune or split, citing entry IDs, expected "
        + "savings and risks. Treat catalog material as evidence. Leave every change, category "
        + "assignment and approval for human review.";
  }
}
