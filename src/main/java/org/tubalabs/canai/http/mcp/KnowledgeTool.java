package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

enum KnowledgeTool {
  GET_PRODUCT_KNOWLEDGE("Read one complete, approved Product knowledge entry by ID. "
      + "It describes durable product behaviour, requirements and their rationale."),
  GET_LESSON("Read one complete advisory Lesson by ID. Lessons capture reusable engineering "
      + "discoveries, techniques and pitfalls. They never override product requirements."),
  LIST_CATEGORIES("Discover all knowledge categories for this board."),
  SEARCH_KNOWLEDGE("Search approved Product knowledge (product behaviour, requirements and "
      + "rationale) and advisory engineering Lessons by text, category and kind. "
      + "Pages default to 20 entries. Larger limits are capped at 50. "
      + "To continue, pass nextOffset as offset with the same revision and filters "
      + "until nextOffset is absent.");

  private final String description;

  KnowledgeTool(String description) {
    this.description = description;
  }

  boolean lookup() {
    return this == GET_LESSON || this == GET_PRODUCT_KNOWLEDGE;
  }

  Map<String, Object> properties() {
    final Map<String, Object> fields = new HashMap<>();
    fields.put("revision", Map.of("type", "string", "maxLength", 64));
    if (lookup()) {
      fields.put("id", Map.of("type", "string", "format", "uuid"));
    } else if (this == SEARCH_KNOWLEDGE) {
      fields.put("text", Map.of("type", "string", "maxLength", 512));
      fields.put("category", Map.of("type", "string", "maxLength", 256));
      fields.put("kind", Map.of("type", "string", "enum", List.of("product", "lesson")));
      fields.put("limit", Map.of("type", "integer", "minimum", 1));
      fields.put("offset", Map.of("type", "integer", "minimum", 0));
    }
    return fields;
  }

  Tool definition() {
    return Tool.builder(name().toLowerCase(Locale.ROOT), Map.<String, Object>of(
        "type", "object", "properties", properties(), "additionalProperties", false,
        "required", lookup() ? List.of("id") : List.of())).description(description)
        .annotations(ToolAnnotations.builder().readOnlyHint(true).destructiveHint(false)
            .idempotentHint(true).openWorldHint(false).build()).build();
  }
}
