package org.tubalabs.canai.integration.ai.prompts;

import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.ai.prompts.contract.ResponseContract;

/** Exact outgoing text and the matching versioned, request-specific response schema. */
public record RenderedPrompt(PromptType type, String text, ResponseContract contract) {
  public PromptReply validateReply(String supplied) {
    return contract.validate(supplied);
  }
}
