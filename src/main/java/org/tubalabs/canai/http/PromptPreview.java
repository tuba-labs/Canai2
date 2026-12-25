package org.tubalabs.canai.http;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptUsage;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplates;
import org.tubalabs.canai.integration.ai.prompts.template.PromptVariables;

/** Show saved instructions without preparing a ticket or acknowledging any fragment updates. */
record PromptPreview(PromptTemplates templates, BoardSettingsDbo settings) {
  record Part(PromptType type, String condition, String text, String source) {
  }

  List<Part> parts(PromptType type) throws IOException {
    final List<Part> result = new ArrayList<>();
    final List<String> variables = templates.get(type).variables();
    final boolean shared = variables.contains(PromptVariables.COMMON_INSTRUCTIONS);
    final List<String> common = shared ? templates.get(PromptType.COMMON_INSTRUCTIONS).variables()
        : List.of();
    final List<String> discussion = type == PromptType.INVESTIGATION
        && !settings.knowledgeDisabled()
        ? templates.get(PromptType.DISCUSSION_SUGGESTIONS).variables() : List.of();
    for (final Map.Entry<PromptType, String> use : PromptUsage.parts(type).entrySet()) {
      final PromptType part = use.getKey();
      final boolean enabled = switch (part) {
        case WHIP -> settings.showWhip();
        case COMMON_INSTRUCTIONS -> shared;
        case BOARD_KNOWLEDGE -> !settings.knowledgeDisabled() && shared
            && templates.common().includesBoardKnowledge();
        case KNOWLEDGE_DISABLED -> settings.knowledgeDisabled();
        case CATEGORY_RULES -> type == PromptType.INVESTIGATION
            || type == PromptType.INVESTIGATION_INTERVIEW
            || variables.contains("categoryInstructions")
            || common.contains("categoryInstructions");
        case DISCUSSION_SUGGESTIONS, DISCUSSION_LESSONS, INVESTIGATION_LOOKUP ->
            !settings.knowledgeDisabled();
        case KNOWLEDGE_SUGGESTIONS, PRODUCT_KNOWLEDGE, PRODUCT_EVIDENCE, KNOWLEDGE_REMOVALS ->
            !settings.knowledgeDisabled() && (!type.integratesTesting() || shared)
                && (type != PromptType.INVESTIGATION || discussion.contains(
                    part == PromptType.KNOWLEDGE_REMOVALS ? "knowledgeRemovals"
                        : "productProposalCriteria"));
        default -> true;
      };
      if (enabled) {
        final PromptTemplate template = templates.get(part);
        final String text = switch (part) {
          case KNOWLEDGE_SUGGESTIONS -> template.render(Map.of("maxFactCharacters",
              Integer.toString(settings.factLimit())));
          case COMMON_INSTRUCTIONS -> templates.common().preview(settings.knowledgeDisabled());
          default -> template.variables().isEmpty()
              ? template.render(Map.of()) : template.text();
        };
        final String source = switch (template.origin()) {
          case BUNDLED -> "Bundled";
          case APP -> "App override";
          case BOARD -> "Board override";
        };
        result.add(new Part(part, use.getValue(), text.strip(), source));
      }
    }
    return result;
  }
}
