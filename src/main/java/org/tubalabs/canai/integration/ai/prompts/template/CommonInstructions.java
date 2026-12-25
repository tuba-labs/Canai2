package org.tubalabs.canai.integration.ai.prompts.template;

import java.io.IOException;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Preserve legacy overrides on disk, including their choice of context fields. */
public record CommonInstructions(PromptTemplate common, PromptCatalog catalog,
                                 PromptTemplates templates) {
  private String bundledKnowledge() {
    return catalog.bundled(PromptType.BOARD_KNOWLEDGE).text().strip().replace("\r\n", "\n");
  }

  public boolean includesBoardKnowledge() {
    return common.variables().contains("boardKnowledge")
        || common.text().replace("\r\n", "\n").contains(bundledKnowledge());
  }

  public String preview(boolean disabled) {
    if (disabled) {
      return omitKnowledge(common.includeBoardKnowledge("")
          .replaceFirst("(?ms)^## Board knowledge\\R.*?(?=^## |\\z)", ""));
    }
    if (!common.variables().contains("boardKnowledge") && includesBoardKnowledge()) {
      return common.text().replace("\r\n", "\n").replace(bundledKnowledge(), "${boardKnowledge}");
    }
    return common.text();
  }

  private String text(boolean disabled) throws IOException {
    if (disabled || !includesBoardKnowledge()) {
      return preview(disabled);
    }
    final PromptTemplate current = new PromptTemplate(common.type(), common.origin(),
        preview(false));
    // Quote every dollar at the composition boundary, including a trailing single dollar.
    final String knowledge = templates.fragments().text(PromptType.BOARD_KNOWLEDGE);
    return current.includeBoardKnowledge(knowledge.replace("$", "$$"));
  }

  public PromptTemplate compose(PromptTemplate base, boolean disabled) throws IOException {
    final String shared = text(disabled);
    if (base.origin() == PromptTemplate.Origin.BUNDLED
        && !common.text().contains("## Ticket context")) {
      // A legacy shared override relied on the bundled consumer to provide ticket data.
      final String bundled = catalog.bundled(PromptType.COMMON_INSTRUCTIONS).text();
      final String context = bundled.substring(bundled.indexOf("## Ticket context"))
          .replace("${warmedRepositoryContext}", "");
      final PromptTemplate legacy = new PromptTemplate(base.type(), base.origin(),
          shared + "\n\n${commonInstructions}");
      return base.includeCommonInstructions(legacy.includeCommonInstructions(context).text());
    }
    return base.includeCommonInstructions(shared);
  }

  static String omitKnowledge(String instructions) {
    // Work on template instructions only, before substituting user data.
    return instructions
        .replaceFirst("(?ms)^## Board knowledge\\R.*?(?=^## Ticket context|^testingBranch:|^\\$\\{fullTicket})", "")
        .replace(" Apply approved Product knowledge.", "")
        .replaceAll("(?m)^[^$\\r\\n]*(get_product_knowledge|get_lesson|search_knowledge)"
            + "[^$\\r\\n]*$", "");
  }
}
