package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.knowledge.LessonDbo;

/** The reply supplies only the proposed text. A human selects any replacement target. */
public record InvestigationKnowledge(MemoryService products, LessonService lessons,
                                     MemorySuggestionService reviews) {
  public record Target(UUID id, String revision, String title, String summary,
                       List<String> categories, String content) {
    Target(MemoryDbo entry) {
      this(entry.entryId(), entry.revision(), entry.title(), entry.memorySummary(),
          entry.category(), entry.memory());
    }

    Target(LessonDbo entry) {
      this(entry.entryId(), entry.revision().toString(), entry.summary(), entry.summary(),
          entry.categories(), entry.content());
    }
  }

  public List<Target> targets(Kind kind) {
    final Stream<Target> entries = kind == Kind.PRODUCT
        ? products.getMemories().stream().map(Target::new)
        : lessons.display().stream().map(Target::new);
    return entries.sorted(Comparator.comparing(Target::title, String.CASE_INSENSITIVE_ORDER)
        .thenComparing(Target::id)).toList();
  }

  public void save(UUID exchange, KnowledgeRequest request, Optional<UUID> target, String expected)
      throws IOException {
    final UUID id = target.orElse(exchange);
    synchronized (products) {
      if (request.kind() == Kind.LESSON) {
        products.refreshCategories();
        final Optional<LessonDbo> current = lessons.find(id);
        if (current.filter(entry -> entry.revision().equals(exchange)).isPresent()) {
          return;
        }
        check(current.map(entry -> entry.revision().toString()), target, expected);
        lessons.saveReviewed(id, exchange, request.summary(), request.content(),
            request.category());
      } else {
        products.refreshProducts();
        final Optional<MemoryDbo> current = products.find(id);
        final MemoryDbo entry = MemoryDbo.draft(current.map(MemoryDbo::memoryId).orElse(id + ".md"),
            List.of(request.category()), request.content()).toBuilder()
            .entryId(id).title(current.map(MemoryDbo::title).orElse(request.summary()))
            .memorySummary(request.summary()).build();
        if (current.filter(entry::equals).isPresent()) {
          return;
        }
        check(current.map(MemoryDbo::revision), target, expected);
        products.saveReviewed(entry, expected);
      }
    }
  }

  private static void check(Optional<String> revision, Optional<UUID> target, String expected) {
    if (revision.isPresent() != target.isPresent() || !revision.orElse("").equals(expected)) {
      throw new MemoryReviewConflict("The entry changed. Reopen the request and review it again.");
    }
  }
}
