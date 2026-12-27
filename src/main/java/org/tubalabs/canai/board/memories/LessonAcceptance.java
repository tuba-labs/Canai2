package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Decision;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Outcome;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Publication;

/** Under the catalog lock, pin the new Lesson before writing it. Never reuse a Product target. */
record LessonAcceptance(RepositoryMemoryService products, LessonService lessons,
                        MemorySuggestionFiles files) {
  void accept(MemorySuggestionDbo item, String revision, Supplier<MemoryDbo> draft)
      throws IOException {
    final MemorySuggestionDbo intent;
    if (item.asLesson()) {
      intent = item;
    } else {
      if (!item.canAcceptAsLesson()) {
        throw new MemoryReviewConflict("This proposal cannot be accepted as a Lesson.");
      }
      final MemoryDbo result = draft.get().toBuilder().entryId(UUID.randomUUID())
          .forceFact(false).build();
      final Publication publication = new Publication(revision, result, true);
      intent = item.toBuilder().publication(Optional.of(publication)).build();
      files.record(intent, products);
    }
    final MemoryDbo result = intent.publication().orElseThrow().result();
    if (lessons.find(result.entryId()).isEmpty()) {
      lessons.createReviewed(new LessonDbo(result.entryId(), result.memorySummary(),
          result.memory(), result.category(), item.origin().orElse(null), item.id()));
    }
    final Decision accepted = new Decision(Outcome.ACCEPTED, Instant.now());
    files.record(intent.toBuilder().decision(Optional.of(accepted)).build(), products);
  }
}
