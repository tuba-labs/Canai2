package org.tubalabs.canai.integration.ai.prompts;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.ai.prompts.contract.ResponseContract;

/** Exact outgoing text and the matching versioned, request-specific response schema. */
public record RenderedPrompt(PromptType type, String text, ResponseContract contract,
                             Map<UUID, String> knowledgeRevisions,
                             Optional<String> contextRevision) {
  public RenderedPrompt {
    knowledgeRevisions = Map.copyOf(knowledgeRevisions);
  }

  public RenderedPrompt(PromptType type, String text, ResponseContract contract) {
    this(type, text, contract, Map.of(), Optional.empty());
  }

  public PromptReply validateReply(String supplied) {
    return contract.validate(supplied);
  }
}
