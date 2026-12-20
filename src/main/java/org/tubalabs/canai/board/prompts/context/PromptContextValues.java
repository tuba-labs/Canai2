package org.tubalabs.canai.board.prompts.context;

import static org.tubalabs.canai.board.prompts.context.PromptYaml.NODES;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.integration.ai.prompts.template.PromptVariables;

/** Projects supplied context fields into the blocks and selections a template can request. */
@RequiredArgsConstructor
final class PromptContextValues {
  private final Function<String, JsonNode> fields;
  private final Map<String, JsonNode> values = new HashMap<>();

  String render(String name) {
    final JsonNode value = resolve(name);
    return name.equals("categoryInstructions")
        ? instructions(value) : PromptYaml.render(name, value);
  }

  private static String instructions(JsonNode categories) {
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
        Combine this guidance from the ticket's selected categories. Order implies no priority.
        Workflow constraints, human instructions, approved Product knowledge, communication
        requirements and response contracts always take precedence.""" + sections;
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
