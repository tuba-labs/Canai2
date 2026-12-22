package org.tubalabs.canai.board.knowledge;

import lombok.NonNull;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.tools.MetadataText;

/** A suggested entry, with no authority to choose or replace an existing record. */
public record KnowledgeRequest(@NonNull Kind kind, String summary, String category,
                               String content) {
  public enum Kind {
    PRODUCT, LESSON
  }

  public KnowledgeRequest {
    MemoryCategoryName.require(category);
    if (summary.isBlank() || !MetadataText.singleLine(summary) || content.isBlank()) {
      throw new IllegalArgumentException("Provide a single-line summary and the full entry text.");
    }
    content = content.replace("\r\n", "\n").replace('\r', '\n');
  }
}
