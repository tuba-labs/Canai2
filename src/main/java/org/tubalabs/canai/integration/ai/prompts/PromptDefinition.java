package org.tubalabs.canai.integration.ai.prompts;

import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;

/** One editable operation and the application contract for its reply. */
public record PromptDefinition(PromptType type, ReplyKind reply) {
  public String filename() {
    return type.filename();
  }
}
