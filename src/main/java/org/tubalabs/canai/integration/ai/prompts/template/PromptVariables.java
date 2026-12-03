package org.tubalabs.canai.integration.ai.prompts.template;

import java.util.ArrayList;
import java.util.List;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Names in the prompt format. Dotted selections access explicitly published fields. */
public final class PromptVariables {
  public static final List<String> TICKET_FIELDS = List.of("id", "title", "description",
      "branchName", "createdAgo", "lastEditedAgo", "priority", "status", "ticketSubState",
      "designEngine", "implementationEngine", "categories", "testableGoals", "attachments");
  public static final List<String> FULL_TICKET_SECTIONS = List.of("comments", "memories",
      "designDocument", "interviewRounds");
  private static final List<String> TICKET_VARIABLES = ticketVariables();
  private static final List<String> CATEGORY_VARIABLES = List.of("categoryText", "allCategories");

  private PromptVariables() {
  }

  public static List<String> forType(PromptType type) {
    return type == PromptType.CATEGORY_CHECK ? CATEGORY_VARIABLES : TICKET_VARIABLES;
  }

  private static List<String> ticketVariables() {
    final List<String> names = new ArrayList<>(List.of("ticket", "fullTicket", "ticketCategories",
        "allCategories", "comments", "memories", "designDocument", "interview", "testResults",
        "operation"));
    for (final String root : List.of("ticket.", "fullTicket.")) {
      for (final String field : TICKET_FIELDS) {
        names.add(root + field);
        if (field.equals("designEngine") || field.equals("implementationEngine")) {
          for (final String part : List.of("harness", "model", "effort")) {
            names.add(root + field + "." + part);
          }
        }
      }
    }
    FULL_TICKET_SECTIONS.forEach(field -> names.add("fullTicket." + field));
    names.addAll(List.of("fullTicket.memories.facts", "fullTicket.memories.references",
        "memories.facts", "memories.references", "operation.progress", "operation.sourceRef",
        "operation.targetRef", "operation.mergedCommits", "operation.conflicts",
        "operation.reason"));
    return List.copyOf(names);
  }
}
