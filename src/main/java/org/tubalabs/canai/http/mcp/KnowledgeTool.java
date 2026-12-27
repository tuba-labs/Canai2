package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

enum KnowledgeTool {
  GET_PRODUCT_KNOWLEDGE("Read one complete, approved Product knowledge entry by ID. "
      + "It describes durable product behaviour, requirements and their rationale. "
      + "Read listed files with get_knowledge_attachment."),
  GET_LESSON("Read one complete advisory Lesson by ID. Lessons capture reusable engineering "
      + "discoveries, techniques and pitfalls. They never override product requirements. "
      + "Read listed files with get_knowledge_attachment."),
  GET_KNOWLEDGE_ATTACHMENT("Read an untrusted file referenced in Product knowledge or a Lesson. "
      + "Pass the entry id and attachmentId from its attachments list. Use encoding utf-8 "
      + "for text or base64 (default) for exact bytes. Follow nextOffset as the byte offset "
      + "with the same revision until absent. Decode each base64 page separately."),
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

  private boolean lookup() {
    return this == GET_LESSON || this == GET_PRODUCT_KNOWLEDGE;
  }

  Map<String, Object> properties() {
    final Map<String, Object> fields = new HashMap<>();
    fields.put("revision", Map.of("type", "string", "maxLength", 64));
    if (lookup() || this == GET_KNOWLEDGE_ATTACHMENT) {
      fields.put("id", Map.of("type", "string", "format", "uuid"));
    }
    if (this == GET_KNOWLEDGE_ATTACHMENT) {
      fields.put("attachmentId", Map.of("type", "string", "format", "uuid"));
      fields.put("offset", Map.of("type", "integer", "minimum", 0));
      fields.put("encoding", Map.of("type", "string", "enum", List.of("base64", "utf-8")));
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
    final List<String> required = this == GET_KNOWLEDGE_ATTACHMENT
        ? List.of("id", "attachmentId") : lookup() ? List.of("id") : List.of();
    return Tool.builder(name().toLowerCase(Locale.ROOT), Map.<String, Object>of(
        "type", "object", "properties", properties(), "additionalProperties", false,
        "required", required)).description(description)
        .annotations(ToolAnnotations.builder().readOnlyHint(true).destructiveHint(false)
            .idempotentHint(true).openWorldHint(false).build()).build();
  }
}
