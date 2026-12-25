package org.tubalabs.canai.board.prompts.context;

import static org.tubalabs.canai.board.prompts.context.PromptYaml.NODES;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.prompts.context.PromptEntry.Kind;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate;

/** Only selected categories contribute instructions. Links contribute individual entries. */
@RequiredArgsConstructor
final class CategoryGuidance {
  private final String name;
  private final String description;
  private final Map<Kind, ArrayNode> sections = new EnumMap<>(Kind.class);

  static String render(List<String> selected, JsonNode instructions, List<PromptEntry> entries,
      Optional<PromptTemplate> rules) {
    final Map<String, CategoryGuidance> groups = new TreeMap<>();
    for (final JsonNode instruction : instructions) {
      final String name = instruction.required("category").textValue();
      final String markdown = instruction.required("markdown").textValue();
      if (!markdown.isBlank()) {
        groups.put(MemoryCategoryName.key(name), new CategoryGuidance(name, markdown));
      }
    }
    final boolean guided = !groups.isEmpty();
    // Legacy entries can disagree on spelling. Prefer the resolved ticket selection.
    for (final String name : selected) {
      groups.putIfAbsent(MemoryCategoryName.key(name), new CategoryGuidance(name, ""));
    }
    for (final PromptEntry entry : entries) {
      final String name = entry.category();
      final CategoryGuidance group = groups.computeIfAbsent(MemoryCategoryName.key(name),
          key -> new CategoryGuidance(name, ""));
      group.sections.computeIfAbsent(entry.kind(), key -> NODES.arrayNode()).add(entry.value());
    }
    if (!guided && entries.isEmpty()) {
      return "";
    }
    final StringBuilder text = new StringBuilder(entries.isEmpty()
        ? "## Category instructions" : "## Guidance by category");
    if (guided && rules.isPresent()) {
      final String scope = entries.isEmpty() ? "" : " over category instructions";
      text.append("\n").append(rules.get().render(Map.of("categoryScope", scope)).strip());
    }
    groups.values().forEach(group -> group.appendTo(text));
    return text.toString();
  }

  private void appendTo(StringBuilder text) {
    if (description.isBlank() && sections.isEmpty()) {
      return;
    }
    text.append("\n\n### ").append(name);
    if (!description.isBlank()) {
      text.append("\n\n").append(description);
    }
    sections.forEach((kind, entries) -> text.append("\n\n#### ").append(label(kind))
        .append("\n\n").append(PromptYaml.render("entries", entries).replaceFirst("\\n\\z", "")));
  }

  private static String label(Kind kind) {
    return switch (kind) {
      case FACT -> "Approved Product facts";
      case PRODUCT_REFERENCE -> "Product references";
      case LESSON_REFERENCE -> "Advisory Lesson references";
    };
  }
}
