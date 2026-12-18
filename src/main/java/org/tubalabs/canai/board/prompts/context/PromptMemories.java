package org.tubalabs.canai.board.prompts.context;

import static org.tubalabs.canai.board.prompts.context.PromptYaml.NODES;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Collection;
import java.util.Comparator;
import java.util.Set;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;

final class PromptMemories {
  private PromptMemories() {
  }

  static ObjectNode resolve(KnowledgeSnapshot snapshot, Collection<String> selected,
      Set<String> connected) {
    final ObjectNode knowledge = NODES.objectNode();
    final ArrayNode facts = knowledge.putArray("facts");
    final ArrayNode references = knowledge.putArray("references");
    final ArrayNode lessons = knowledge.putArray("lessons");
    final Set<String> categories = selected.stream().map(MemoryCategoryName::key)
        .collect(Collectors.toSet());
    snapshot.products().values().stream()
        .filter(memory -> connected.contains(memory.memoryId()) || memory.category().stream()
            .map(MemoryCategoryName::key).anyMatch(categories::contains))
        .sorted(Comparator.comparing(MemoryDbo::entryId)).forEach(memory -> {
          if (memory.isFact()) {
            facts.add(memory.memory());
          }
          references.addObject().put("id", memory.entryId().toString())
              .put("summary", memory.memorySummary());
        });
    snapshot.lessons().values().stream().filter(lesson -> lesson.categories().stream()
        .map(MemoryCategoryName::key).anyMatch(categories::contains))
        .sorted(Comparator.comparing(LessonDbo::entryId)).forEach(lesson -> lessons.addObject()
            .put("id", lesson.entryId().toString()).put("summary", lesson.summary()));
    return knowledge;
  }

  static ObjectNode resolve(MemoryService catalog, Collection<String> selected,
      Set<String> connected) {
    final ObjectNode memories = NODES.objectNode();
    final ArrayNode facts = memories.putArray("facts");
    final ArrayNode references = memories.putArray("references");
    final Set<String> categories = selected.stream().map(MemoryCategoryName::key)
        .collect(Collectors.toSet());
    catalog.getMemories().stream()
        .filter(memory -> connected.contains(memory.memoryId()) || memory.category().stream()
            .map(MemoryCategoryName::key).anyMatch(categories::contains))
        .sorted(Comparator.comparing(MemoryDbo::memoryId)).forEach(memory -> {
          if (memory.isFact()) {
            facts.add(memory.memory());
          } else {
            catalog.repositoryPath(memory.memoryId()).ifPresent(path ->
                references.addObject().put("path", path).put("summary", memory.memorySummary()));
          }
        });
    return memories;
  }
}
