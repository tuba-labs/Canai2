package org.tubalabs.canai.board.prompts.context;

import static org.tubalabs.canai.board.prompts.context.PromptYaml.NODES;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.MemoryDbo;

/** Keep the category alongside the exact payload used by the legacy field selections. */
record PromptEntry(String category, Kind kind, ObjectNode value) {
  enum Kind {
    FACT, PRODUCT_REFERENCE, LESSON_REFERENCE
  }

  static PromptEntry product(MemoryDbo product, int limit) {
    final ObjectNode value = NODES.objectNode().put("id", product.entryId().toString());
    final String category = product.category().getFirst();
    return product.fitsFact(limit)
        ? new PromptEntry(category, Kind.FACT, value.put("content", product.memory()))
        : new PromptEntry(category, Kind.PRODUCT_REFERENCE,
            value.put("summary", product.memorySummary()));
  }

  static PromptEntry lesson(LessonDbo lesson) {
    return new PromptEntry(lesson.categories().getFirst(), Kind.LESSON_REFERENCE,
        NODES.objectNode().put("id", lesson.entryId().toString()).put("summary", lesson.summary()));
  }
}
