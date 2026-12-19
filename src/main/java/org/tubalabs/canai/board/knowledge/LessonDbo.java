package org.tubalabs.canai.board.knowledge;

import java.util.List;
import java.util.UUID;

public record LessonDbo(UUID entryId, String summary, String content, List<String> categories,
                        KnowledgeOrigin origin) {
  public LessonDbo {
    categories = List.copyOf(categories);
  }
}
