package org.tubalabs.canai.board.prompts.context;

import static org.tubalabs.canai.board.prompts.context.PromptYaml.NODES;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Collection;
import java.util.Comparator;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryDbo;

public final class PromptMemories {
  private PromptMemories() {
  }

  static ObjectNode resolve(KnowledgeSnapshot snapshot, Collection<String> selected,
      Set<String> connected, int factLimit) {
    return resolve(snapshot, selected, connected, Set.of(), factLimit);
  }

  public static String selection(KnowledgeSnapshot snapshot, Set<String> categories,
      Set<UUID> products, Set<UUID> lessons, int factLimit) {
    final Set<String> ids = products.stream().map(UUID::toString).collect(Collectors.toSet());
    return PromptYaml.render("knowledge", resolve(snapshot, categories, ids, lessons, factLimit));
  }

  private static ObjectNode resolve(KnowledgeSnapshot snapshot, Collection<String> selected,
      Set<String> connected, Set<UUID> selectedLessons, int factLimit) {
    final ObjectNode knowledge = NODES.objectNode();
    final ObjectNode product = knowledge.putObject("productKnowledge");
    final ArrayNode facts = product.putArray("facts");
    final ArrayNode references = product.putArray("references");
    final ArrayNode lessons = knowledge.putObject("lessons").putArray("references");
    final Set<String> categories = selected.stream().map(MemoryCategoryName::key)
        .collect(Collectors.toSet());
    snapshot.products().values().stream()
        .filter(memory -> connected.contains(memory.memoryId())
            || connected.contains(memory.entryId().toString()) || memory.category().stream()
            .map(MemoryCategoryName::key).anyMatch(categories::contains))
        .sorted(Comparator.comparing(MemoryDbo::entryId)).forEach(memory -> {
          if (memory.fitsFact(factLimit)) {
            facts.addObject().put("id", memory.entryId().toString())
                .put("content", memory.memory());
          } else {
            references.addObject().put("id", memory.entryId().toString())
                .put("summary", memory.memorySummary());
          }
        });
    snapshot.lessons().values().stream()
        .filter(lesson -> selectedLessons.contains(lesson.entryId()) || lesson.categories().stream()
            .map(MemoryCategoryName::key).anyMatch(categories::contains))
        .sorted(Comparator.comparing(LessonDbo::entryId)).forEach(lesson -> lessons.addObject()
            .put("id", lesson.entryId().toString()).put("summary", lesson.summary()));
    return knowledge;
  }
}
