package org.tubalabs.canai.board.prompts.context;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.tubalabs.canai.board.prompts.context.PromptYaml.YAML;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.template.PromptFragments;

/** Only changes to the selected guidance invalidate its reuse on a resumed thread. */
public record InvestigationGuidance(String text, UUID fingerprint, String revision) {

  public static InvestigationGuidance resolve(KnowledgeVersion version,
      List<CategoryInstructionsDbo> instructions, int factLimit, boolean tools,
      PromptFragments fragments) throws IOException {
    final List<String> names = instructions.stream()
        .map(CategoryInstructionsDbo::category).toList();
    final ObjectNode knowledge = PromptMemories.resolve(version.snapshot(), names, Set.of(),
        factLimit);
    final String guidance = CategoryGuidance.render(List.of(), YAML.valueToTree(instructions),
        List.of(), Optional.of(fragments.lookup().get(PromptType.CATEGORY_RULES)));
    final String header = fragments.lines(PromptType.INVESTIGATION_EXPERTISE)
        + (tools ? fragments.lines(PromptType.INVESTIGATION_LOOKUP) : "")
        + PromptYaml.render("ticketCategories", YAML.valueToTree(names)) + guidance + "\n\n";
    // Reference bodies can change without changing their summaries or IDs.
    final StringBuilder revisions = new StringBuilder();
    for (final JsonNode reference : knowledge.path("productKnowledge").path("references")) {
      final MemoryDbo product = version.snapshot().products().get(id(reference));
      revisions.append(product.revision());
    }
    for (final JsonNode reference : knowledge.path("lessons").path("references")) {
      final LessonDbo lesson = version.snapshot().lessons().get(id(reference));
      revisions.append(lesson.revision());
    }
    final String text = header + PromptYaml.render("knowledge", knowledge);
    return new InvestigationGuidance(text, UUID.nameUUIDFromBytes((text + revisions)
        .getBytes(UTF_8)), version.revision());
  }

  private static UUID id(JsonNode reference) {
    return UUID.fromString(reference.required("id").asText());
  }
}
