package org.tubalabs.canai.integration.ai.prompts.template;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.tubalabs.canai.integration.ai.prompts.PromptPrefix;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Resolve on use, including follow-ups on an existing thread. Never evaluate inserted text. */
public record PromptFragments(PromptTemplates.Lookup lookup) {
  public String text(PromptType type) throws IOException {
    return lookup.get(type).render(Map.of()).strip();
  }

  public String lines(PromptType type) throws IOException {
    return text(type).replace("\r\n", "\n") + "\n";
  }

  public String prefix(PromptType type, boolean whip, boolean sequential) throws IOException {
    final StringBuilder result = new StringBuilder();
    for (final PromptType part : PromptPrefix.parts(type, whip, sequential)) {
      if (!result.isEmpty()) {
        result.append(switch (part) {
          case QUESTION_GUIDANCE -> type == PromptType.INVESTIGATION_INTERVIEW
              ? "\n\n## Questions\n" : " ";
          case WHIP, PUBLICATION -> "\n";
          default -> "\n\n";
        });
      }
      result.append(part == PromptType.SEQUENTIAL_SUBTASKS ? lines(part) : text(part));
    }
    return result.toString();
  }

  public String productProposalCriteria() throws IOException {
    return text(PromptType.PRODUCT_KNOWLEDGE) + "\n\n" + text(PromptType.PRODUCT_EVIDENCE);
  }

  public String findings(int limit) throws IOException {
    return lookup.get(PromptType.KNOWLEDGE_SUGGESTIONS)
        .render(Map.of("maxFactCharacters", Integer.toString(limit))).strip()
        + "\n\n" + productProposalCriteria() + "\n\n" + text(PromptType.KNOWLEDGE_REMOVALS);
  }

  public String discussionSuggestions(int limit) throws IOException {
    final PromptTemplate template = lookup.get(PromptType.DISCUSSION_SUGGESTIONS);
    final Map<String, String> values = new HashMap<>();
    values.put("maxFactCharacters", Integer.toString(limit));
    if (template.variables().contains("productProposalCriteria")) {
      values.put("productProposalCriteria", productProposalCriteria());
    }
    if (template.variables().contains("knowledgeRemovals")) {
      values.put("knowledgeRemovals", text(PromptType.KNOWLEDGE_REMOVALS));
    }
    return template.render(values).strip() + "\n";
  }
}
