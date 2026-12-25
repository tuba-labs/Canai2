package org.tubalabs.canai.board.prompts.context;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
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
    final ObjectNode matches = alternateNames(scope, names);
    if (!matches.isEmpty()) {
      scope.set("alternateNames", matches);
    }
    return Map.of("classificationScope", PromptYaml.render("classificationScope", scope),
        "allCategories", TicketPromptContext.allCategories(input.categories()));
  }

  private static ObjectNode alternateNames(ObjectNode scope, Map<String, List<String>> names) {
    final ObjectNode matches = PromptYaml.NODES.objectNode();
    names.forEach((category, aliases) -> {
      final ArrayNode mentioned = PromptYaml.NODES.arrayNode();
      for (final String alias : aliases) {
        final Pattern name = Pattern.compile("(?iU)(?<!\\w)" + Pattern.quote(alias) + "(?!\\w)");
        if (mentions(scope, name)) {
          mentioned.add(alias);
        }
      }
      if (!mentioned.isEmpty()) {
        matches.set(category, mentioned);
      }
    });
    return matches;
  }

  // Search each evidence value separately so keys and adjacent fields cannot supply a name.
  private static boolean mentions(JsonNode evidence, Pattern name) {
    if (evidence.isTextual()) {
      return name.matcher(evidence.textValue()).find();
    }
    for (final JsonNode child : evidence) {
      if (mentions(child, name)) {
        return true;
      }
    }
    return false;
  }
}
