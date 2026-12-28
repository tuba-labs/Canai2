package org.tubalabs.canai.integration.ai.prompts;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.ai.prompts.contract.ResponseContract;

/** Exact outgoing text and the matching versioned, request-specific response schema. */
public record RenderedPrompt(PromptType type, String text, ResponseContract contract,
                             Map<UUID, String> knowledgeRevisions,
                             Optional<String> contextRevision,
                             Optional<Set<UUID>> suppliedKnowledge) {
  public RenderedPrompt(PromptType type, String text, ResponseContract contract,
      Map<UUID, String> knowledgeRevisions, Optional<String> contextRevision) {
    this(type, text, contract, knowledgeRevisions, contextRevision, Optional.empty());
  }

  public RenderedPrompt {
    if (type.fragment()) {
      throw new IllegalArgumentException("A shared fragment cannot run independently.");
    }
    knowledgeRevisions = Map.copyOf(knowledgeRevisions);
    suppliedKnowledge = suppliedKnowledge.map(Set::copyOf);
  }

  public RenderedPrompt(PromptType type, String text, ResponseContract contract) {
    this(type, text, contract, Map.of(), Optional.empty());
  }

  public RenderedPrompt withText(String message) {
    return new RenderedPrompt(type, message, contract, knowledgeRevisions, contextRevision,
        suppliedKnowledge);
  }

  public PromptReply validateReply(String supplied) {
    return contract.validate(supplied);
  }
}
