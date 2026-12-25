package org.tubalabs.canai.board.prompts.context;

import static org.tubalabs.canai.board.prompts.context.PromptYaml.NODES;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.integration.ai.prompts.template.PromptVariables;

/** Projects supplied context fields into the blocks and selections a template can request. */
@RequiredArgsConstructor
final class PromptContextValues {
  private final Function<String, JsonNode> fields;
  private final Map<String, JsonNode> values = new HashMap<>();

  void goalsInContract() {
    values.put("ticket.testableGoals", NODES.textNode("See Goals in Final reply"));
  }

  String render(String name) {
    final JsonNode value = resolve(name);
    return name.equals("categoryInstructions")
        ? instructions(value) : PromptYaml.render(name, value);
  }

  Set<UUID> supplied(List<String> names) {
    final Set<UUID> ids = new HashSet<>();
    for (final String name : names) {
      final String source = sourceName(name);
      switch (source) {
        case "fullTicket" -> {
          collect(resolve("productKnowledge"), ids);
          collect(resolve("lessons"), ids);
        }
        case "productKnowledge", "lessons", "memories", "productKnowledge.facts",
            "productKnowledge.references", "memories.facts", "memories.references",
            "lessons.references" -> collect(resolve(source), ids);
        default -> { }
      }
    }
    return Set.copyOf(ids);
  }

  private static void collect(JsonNode selection, Set<UUID> ids) {
    selection.findValuesAsText("id").forEach(id -> ids.add(UUID.fromString(id)));
  }

  static String instructions(JsonNode categories) {
    final StringBuilder sections = new StringBuilder();
    for (final JsonNode category : categories) {
      final String markdown = category.required("markdown").textValue();
      if (!markdown.isBlank()) {
        sections.append("\n\n### ").append(category.required("category").textValue())
            .append("\n\n").append(markdown);
      }
    }
    if (sections.isEmpty()) {
      return "";
    }
    return """
        ## Category instructions
        - Combine all selected guidance. Order implies no priority.
        - Workflow constraints, human instructions, approved Product knowledge,
          communication rules and response contracts take precedence.""" + sections;
  }

  static String sourceName(String name) {
    if (name.equals("ticketCategories")) {
      return "ticket.categories";
    }
    if (!name.startsWith("fullTicket.")) {
      return name;
    }
    final String field = name.substring("fullTicket.".length());
    return switch (field) {
      case "interviewRounds" -> "interview";
      case "comments", "designDocument", "memories", "memories.facts", "memories.references",
          "productKnowledge", "productKnowledge.facts",
          "productKnowledge.references", "lessons", "lessons.references" -> field;
      default -> "ticket." + field;
    };
  }

  private JsonNode resolve(String name) {
    final String source = sourceName(name);
    final JsonNode cached = values.get(source);
    if (cached != null) {
      return cached;
    }
    final JsonNode value = select(source);
    values.put(source, value);
    return value;
  }

  private JsonNode select(String name) {
    final int dot = name.lastIndexOf('.');
    if (dot > 0 && !name.substring(0, dot).equals("ticket")) {
      return resolve(name.substring(0, dot)).path(name.substring(dot + 1));
    }
    return switch (name) {
      case "ticket" -> ticket(name, PromptVariables.TICKET_FIELDS);
      case "fullTicket" -> ticket(name, PromptVariables.FULL_TICKET_FIELDS);
      case "memories" -> resolve("productKnowledge");
      default -> fields.apply(name);
    };
  }

  private ObjectNode ticket(String name, List<String> names) {
    final ObjectNode ticket = NODES.objectNode();
    names.forEach(key -> ticket.set(key, resolve(name + "." + key)));
    return ticket;
  }
}
