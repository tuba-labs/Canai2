package org.tubalabs.canai.board.prompts.context;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.prompts.PromptInput.Classification;

/** Explicit allowlist independent of the work prompt, knowledge snapshot and attachments. */
public final class ClassificationContext {
  private ClassificationContext() {
  }

  public static Map<String, String> fields(TicketGitRepoStorage store, Classification input,
      Map<String, List<String>> names) {
    final TicketId id = input.id();
    final TicketDbo ticket = store.tickets().find(id).orElseThrow();
    final ObjectNode scope = PromptYaml.NODES.objectNode()
        .put("title", ticket.title()).put("description", ticket.text());
    final ArrayNode goals = scope.putArray("testableGoals");
    store.goals().list(id, false).forEach(goal -> goals.add(goal.text()));
    if (input.implementation()) {
      store.design().getDesignDocument(id).filter(text -> !text.isBlank())
          .ifPresent(text -> scope.put("designDocument", text));
      final ArrayNode interview = PromptYaml.NODES.arrayNode();
      store.input().history(id).forEach(round -> store.inputQuestions().list(id, round.id())
          .forEach(item -> item.answer().ifPresent(answer -> {
            final ObjectNode row = interview.addObject().put("question", item.question())
                .put("answer", answer);
            item.comment().ifPresent(comment -> row.put("comment", comment));
          })));
      if (!interview.isEmpty()) {
        scope.set("interview", interview);
      }
    }
    if (!names.isEmpty()) {
      scope.set("alternateNames", PromptYaml.YAML.valueToTree(names));
    }
    return Map.of("classificationScope", PromptYaml.render("classificationScope", scope),
        "allCategories", TicketPromptContext.allCategories(input.categories()));
  }
}
