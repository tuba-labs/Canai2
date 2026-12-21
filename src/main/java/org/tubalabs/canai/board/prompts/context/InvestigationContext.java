package org.tubalabs.canai.board.prompts.context;

import java.util.List;
import java.util.Map;
import org.tubalabs.canai.integration.ai.prompts.PromptInput.Investigation;

public final class InvestigationContext {
  private InvestigationContext() {
  }

  public static Map<String, String> fields(Investigation input, List<String> categories) {
    final String repository = PromptYaml.render("repository", PromptYaml.YAML.valueToTree(
        Map.of("testingBranch", input.branch(), "currentCommit", input.commit(),
            "previousCommit", input.previous().orElse("none"))));
    final String attachments = PromptYaml.render("attachments",
        PromptYaml.YAML.valueToTree(input.files()));
    return Map.of("repository", repository, "attachments", attachments, "message", input.message(),
        "conversionInstructions", input.message(),
        "allCategories", TicketPromptContext.allCategories(categories));
  }

  public static String followUp(Investigation input) {
    final Map<String, String> fields = fields(input, List.of());
    return fields.get("repository") + fields.get("attachments") + "\n" + input.message();
  }
}
