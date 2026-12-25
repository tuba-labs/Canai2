package org.tubalabs.canai.board.prompts.context;

import static org.tubalabs.canai.board.prompts.context.PromptYaml.NODES;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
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
    return fields(select(snapshot, selected, connected, Set.of(), factLimit));
  }

  public static String selection(KnowledgeSnapshot snapshot, Set<String> categories,
      Set<UUID> products, Set<UUID> lessons, int factLimit) {
    final Set<String> ids = products.stream().map(UUID::toString).collect(Collectors.toSet());
    return PromptYaml.render("knowledge",
        fields(select(snapshot, categories, ids, lessons, factLimit)));
  }

  static ObjectNode fields(List<PromptEntry> entries) {
    final ObjectNode knowledge = NODES.objectNode();
    final ObjectNode product = knowledge.putObject("productKnowledge");
    final ArrayNode facts = product.putArray("facts");
    final ArrayNode references = product.putArray("references");
    final ArrayNode lessons = knowledge.putObject("lessons").putArray("references");
    for (final PromptEntry entry : entries) {
      switch (entry.kind()) {
        case FACT -> facts.add(entry.value());
        case PRODUCT_REFERENCE -> references.add(entry.value());
        case LESSON_REFERENCE -> lessons.add(entry.value());
      }
    }
    return knowledge;
  }

  static List<PromptEntry> select(KnowledgeSnapshot snapshot, Collection<String> selected,
      Set<String> connected, Set<UUID> selectedLessons, int factLimit) {
    final List<PromptEntry> entries = new ArrayList<>();
    final Set<String> categories = selected.stream().map(MemoryCategoryName::key)
        .collect(Collectors.toSet());
    snapshot.products().values().stream()
        .filter(memory -> connected.contains(memory.memoryId())
            || connected.contains(memory.entryId().toString()) || memory.category().stream()
            .map(MemoryCategoryName::key).anyMatch(categories::contains))
        .sorted(Comparator.comparing(MemoryDbo::entryId))
        .forEach(memory -> entries.add(PromptEntry.product(memory, factLimit)));
    snapshot.lessons().values().stream()
        .filter(lesson -> selectedLessons.contains(lesson.entryId()) || lesson.categories().stream()
            .map(MemoryCategoryName::key).anyMatch(categories::contains))
        .sorted(Comparator.comparing(LessonDbo::entryId))
        .forEach(lesson -> entries.add(PromptEntry.lesson(lesson)));
    return entries;
  }
}
