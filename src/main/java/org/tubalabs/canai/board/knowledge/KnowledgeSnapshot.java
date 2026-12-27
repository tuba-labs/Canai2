package org.tubalabs.canai.board.knowledge;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Outcome;

/** Only human-approved entries and already published Lessons participate in lookup. */
public record KnowledgeSnapshot(Map<UUID, MemoryDbo> products, Map<UUID, LessonDbo> lessons) {
  public KnowledgeSnapshot {
    products = Map.copyOf(products);
    lessons = Map.copyOf(lessons);
  }

  public static KnowledgeSnapshot of(MemoryService approved, List<LessonDbo> published) {
    return of(approved.getMemories(), published);
  }

  public static KnowledgeSnapshot of(Collection<MemoryDbo> approved, List<LessonDbo> published) {
    final Map<UUID, LessonDbo> current = new HashMap<>();
    published.forEach(lesson -> current.put(lesson.entryId(), lesson));
    current.values().removeIf(lesson -> MemoryCategoryName.assigned(lesson.categories()).isEmpty());
    return new KnowledgeSnapshot(approved.stream()
        .filter(product -> MemoryCategoryName.assigned(product.category()).isPresent())
        .collect(Collectors.toMap(MemoryDbo::entryId, Function.identity())), current);
  }

  /** Keep the supplied summary only while the exact reviewed text is still approved. */
  public KnowledgeSnapshot withReviewedSummaries(List<MemorySuggestionDbo> reviews) {
    return withReviewedSummaries(reviews, UnaryOperator.identity());
  }

  public KnowledgeSnapshot withReviewedSummaries(List<MemorySuggestionDbo> reviews,
      UnaryOperator<MemoryDbo> resolve) {
    final Map<UUID, MemoryDbo> entries = new HashMap<>(products);
    for (final MemorySuggestionDbo review : reviews) {
      final MemoryDbo saved = products.get(review.entryId());
      if (saved != null && !review.asLesson() && review.summary().isPresent()
          && review.decision().filter(item -> item.outcome() == Outcome.ACCEPTED).isPresent()
          && review.proposal().content().equals(saved.memory())
          && review.publication().filter(item -> resolve.apply(item.result()).equals(saved))
              .isPresent()) {
        entries.put(review.entryId(), saved.toBuilder()
            .memorySummary(review.summary().orElseThrow()).build());
      }
    }
    return new KnowledgeSnapshot(entries, lessons);
  }

  public Map<UUID, String> revisions() {
    final Map<UUID, String> revisions = new HashMap<>();
    products.forEach((id, product) -> revisions.put(id, product.revision()));
    lessons.forEach((id, lesson) -> revisions.put(id, lesson.revision().toString()));
    return Map.copyOf(revisions);
  }
}
