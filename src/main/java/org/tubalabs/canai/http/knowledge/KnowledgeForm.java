package org.tubalabs.canai.http.knowledge;

import java.util.List;
import java.util.Objects;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;

record KnowledgeForm(String summary, String categories, String body, Boolean forceFact) {
  static final String CHOOSE_CATEGORY = "Choose an existing category to create an entry.";

  KnowledgeForm {
    summary = Objects.requireNonNullElse(summary, "");
    categories = Objects.requireNonNullElse(categories, "");
    body = Objects.requireNonNullElse(body, "");
    forceFact = Boolean.TRUE.equals(forceFact);
  }

  KnowledgeForm(MemoryDbo entry) {
    this(entry.memorySummary(), MemoryCategoryName.assigned(entry.category())
        .orElse(""), entry.memory(), entry.forceFact());
  }

  KnowledgeForm(LessonDbo lesson) {
    this(lesson.summary(), MemoryCategoryName.assigned(lesson.categories()).orElse(""),
        lesson.content(), false);
  }

  String productSummary() {
    if (!summary.isBlank() || !TicketAttachmentReferences.matcher(body).find()) {
      return summary.strip();
    }
    final String readable = TicketAttachmentReferences.matcher(body).replaceAll("[attachment]");
    return MemoryDbo.preview(readable).memorySummary();
  }

  private void validateText(boolean product) {
    if (summary.isBlank() && !product) {
      throw new Invalid("summary", "Enter a lesson summary.");
    }
    if (body.isBlank()) {
      throw new Invalid("body", product ? "Enter the entry text." : "Enter the lesson text.");
    }
  }

  List<String> validateNewEntry(KnowledgeFilter filter, List<String> catalog) {
    final String category = filter.selectedCategory(catalog).orElseThrow(() ->
        new Invalid("category", CHOOSE_CATEGORY));
    validateText(true);
    return List.of(category);
  }

  List<String> validate(boolean product, List<String> catalog) {
    validateText(product);
    try {
      final String name = MemoryCategoryName.normalize(categories);
      final String key = MemoryCategoryName.key(name);
      return List.of(catalog.stream().filter(item -> MemoryCategoryName.key(item).equals(key))
          .findFirst().orElse(name));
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
