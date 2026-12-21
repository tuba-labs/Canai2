package org.tubalabs.canai.board.prompts.context;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.tubalabs.canai.board.prompts.context.PromptYaml.YAML;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;
import org.tubalabs.canai.board.memories.MemoryDbo;

/** Only changes to the selected guidance invalidate its reuse on a resumed thread. */
public record InvestigationGuidance(String text, UUID fingerprint, String revision) {
  private static final String RULES = """
      ## Investigation expertise
      Replace all previous category guidance with this selection. Keep conversation decisions.
      Work read-only. Human instructions, approved Product knowledge and the investigation
      rules and reply contract take precedence over category guidance. Lessons are advisory.
      These categories guide discussion only. Choose ticket categories independently.
      """;
  private static final String LOOKUP = """
      Facts are complete. Read every Product knowledge reference with get_product_knowledge
      and every Lesson reference with get_lesson by ID. If a read fails, mention the gap.
      You may search_knowledge for other relevant context without changing the selection.
      """;

  public static InvestigationGuidance resolve(KnowledgeVersion version,
      List<CategoryInstructionsDbo> instructions, int factLimit, boolean tools) {
    final List<String> names = instructions.stream()
        .map(CategoryInstructionsDbo::category).toList();
    final ObjectNode knowledge = PromptMemories.resolve(version.snapshot(), names, Set.of(),
        factLimit);
    final String guidance = PromptContextValues.instructions(YAML.valueToTree(instructions));
    final String header = RULES + (tools ? LOOKUP : "")
        + PromptYaml.render("ticketCategories", YAML.valueToTree(names)) + guidance + "\n\n";
    // Reference bodies can change without changing their summaries or IDs.
    final StringBuilder revisions = new StringBuilder();
    for (final JsonNode reference : knowledge.path("productKnowledge").path("references")) {
      final MemoryDbo product = version.snapshot().products().get(id(reference));
      if (tools) {
        revisions.append(product.revision());
      } else {
        ((ObjectNode) reference).put("content", product.memory());
      }
    }
    for (final JsonNode reference : knowledge.path("lessons").path("references")) {
      final LessonDbo lesson = version.snapshot().lessons().get(id(reference));
      if (tools) {
        revisions.append(lesson.revision());
      } else {
        ((ObjectNode) reference).put("content", lesson.content());
      }
    }
    final String text = header + PromptYaml.render("knowledge", knowledge);
    return new InvestigationGuidance(text, UUID.nameUUIDFromBytes((text + revisions)
        .getBytes(UTF_8)), version.revision());
  }

  private static UUID id(JsonNode reference) {
    return UUID.fromString(reference.required("id").asText());
  }
}
