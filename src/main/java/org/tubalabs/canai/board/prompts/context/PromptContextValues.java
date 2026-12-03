package org.tubalabs.canai.board.prompts.context;

import static org.tubalabs.canai.board.prompts.context.PromptYaml.NODES;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.HashMap;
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
    return PromptYaml.render(name, resolve(name));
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
      case "comments", "designDocument", "memories", "memories.facts", "memories.references" ->
          field;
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
      case "ticket" -> {
        final ObjectNode ticket = NODES.objectNode();
        PromptVariables.TICKET_FIELDS.forEach(key -> ticket.set(key, resolve("ticket." + key)));
        yield ticket;
      }
      case "fullTicket" -> {
        final ObjectNode full = NODES.objectNode().setAll((ObjectNode) resolve("ticket"));
        for (final String key : PromptVariables.FULL_TICKET_SECTIONS) {
          full.set(key, resolve("fullTicket." + key));
        }
        yield full;
      }
      default -> fields.apply(name);
    };
  }
}
