package org.tubalabs.canai.integration.ai.prompts;

import java.util.Optional;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;

/** Editable prompts have a reply contract unless they are included in another prompt. */
public record PromptDefinition(PromptType type, Optional<ReplyKind> replyKind) {
  public PromptDefinition(PromptType type, ReplyKind reply) {
    this(type, Optional.of(reply));
  }

  public static PromptDefinition fragment(PromptType type) {
    return new PromptDefinition(type, Optional.empty());
  }

  public ReplyKind reply() {
    return replyKind.orElseThrow(() -> new IllegalArgumentException(
        filename() + " is a shared fragment and cannot run independently."));
  }

  public String filename() {
    return type.filename();
  }
}
