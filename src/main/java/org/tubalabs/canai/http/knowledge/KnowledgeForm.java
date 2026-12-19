package org.tubalabs.canai.http.knowledge;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.tools.MetadataText;

record KnowledgeForm(String title, String summary, String categories, String body) {
  KnowledgeForm {
    title = Objects.requireNonNullElse(title, "");
    summary = Objects.requireNonNullElse(summary, "");
    categories = Objects.requireNonNullElse(categories, "");
    body = Objects.requireNonNullElse(body, "");
  }

  KnowledgeForm(MemoryDbo entry) {
    this(entry.title(), entry.memorySummary(), String.join(", ", entry.category()), entry.memory());
  }

  KnowledgeForm(LessonDbo lesson) {
    this("", lesson.summary(), String.join(", ", lesson.categories()), lesson.content());
  }

  List<String> validate(boolean product, List<String> catalog) {
    if (product && (title.isBlank() || !MetadataText.singleLine(title))) {
      throw new Invalid("title", "Enter a single-line title.");
    }
    if (summary.isBlank() && !product) {
      throw new Invalid("summary", "Enter a lesson summary.");
    }
    if (body.isBlank()) {
      throw new Invalid("body", product ? "Enter the entry text." : "Enter the lesson text.");
    }
    if (categories.isBlank()) {
      return List.of();
    }
    try {
      final List<String> names = Arrays.stream(categories.split(",", -1))
          .map(MemoryCategoryName::normalize).map(name -> catalog.stream()
              .filter(item -> MemoryCategoryName.key(item).equals(MemoryCategoryName.key(name)))
              .findFirst().orElse(name)).toList();
      MemoryCategoryName.keys(names);
      return names;
    } catch (final IllegalArgumentException e) {
      throw new Invalid("categories", e);
    }
  }

  static final class Invalid extends IllegalArgumentException {
    final String field;

    Invalid(String field, String message) {
      super(message);
      this.field = field;
    }

    Invalid(String field, IllegalArgumentException cause) {
      super(cause.getMessage(), cause);
      this.field = field;
    }
  }
}
