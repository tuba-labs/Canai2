package org.tubalabs.canai.board.knowledge;

import java.util.List;
import java.util.function.Function;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.tools.MetadataText;

/** A suggested entry, with no authority to choose or replace an existing record. */
public record KnowledgeRequest(@NonNull Kind kind, String summary, String category,
                               String content) {
  @RequiredArgsConstructor
  public enum Kind {
    PRODUCT(List.of("quote", "source", "justification")),
    LESSON(List.of("evidence", "repositoryRelevance"));

    @Getter
    @Accessors(fluent = true)
    private final List<String> evidenceFields;

    public boolean supported(Function<String, ?> field) {
      return evidenceFields.stream().allMatch(name -> field.apply(name) instanceof String text
          && text.codePoints().anyMatch(c -> !Character.isWhitespace(c)
              && !Character.isSpaceChar(c)));
    }
  }

  public KnowledgeRequest {
    MemoryCategoryName.require(category);
    if (summary.isBlank() || !MetadataText.singleLine(summary) || content.isBlank()) {
      throw new IllegalArgumentException("Provide a single-line summary and the full entry text.");
    }
    content = content.replace("\r\n", "\n").replace('\r', '\n');
  }
}
