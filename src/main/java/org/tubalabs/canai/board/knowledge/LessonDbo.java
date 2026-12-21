package org.tubalabs.canai.board.knowledge;

import java.util.List;
import java.util.UUID;
import lombok.Builder;

@Builder(toBuilder = true)
public record LessonDbo(UUID entryId, String summary, String content, List<String> categories,
                        KnowledgeOrigin origin, UUID revision) {
  public LessonDbo(UUID entryId, String summary, String content, List<String> categories,
      KnowledgeOrigin origin) {
    this(entryId, summary, content, categories, origin, origin.exchange());
  }

  public LessonDbo {
    categories = List.copyOf(categories);
    if (revision == null) {
      revision = origin.exchange();
    }
    if (summary == null || summary.isBlank() || content == null || content.isBlank()) {
      throw new IllegalArgumentException("Enter a Lesson summary and body.");
    }
  }
}
