package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.board.categories.CategoryReview;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.memories.CategoryConsolidation;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;

/** Reuse the category queue for pair suppression and locked revision checks. */
record DreamMerges(CategoryConsolidation queue, DreamJournal journal) {
  void submit(DreamReviewDbo row, boolean automatic) throws IOException {
    final DreamFinding item = row.finding();
    final CategoryReview pair = journal.categories(row.run()).propose(item.category(),
        item.content(), item.reason() + "\n" + item.citation() + " / " + item.evidence());
    final CategoryReview review = new CategoryReview(pair.proposal().toBuilder().id(row.id())
        .build(), pair.recommended(), pair.other());
    try {
      queue.suggest(List.of(review));
      final Optional<CategoryReview> pending = queue.pending().stream()
          .filter(value -> value.proposal().revision().equals(review.proposal().revision()))
          .findFirst();
      if (pending.isEmpty()) {
        save(row, State.STALE);
      } else if (automatic && !review.conflict()
          && pending.get().proposal().id().equals(row.id())) {
        queue.approve(row.id(), item.category(), "");
        save(row, State.AUTOMATIC);
      } else {
        save(row, State.CATEGORY_REVIEW);
      }
    } catch (final MemoryReviewConflict stale) {
      save(row, State.STALE);
    }
  }

  private void save(DreamReviewDbo row, State state) throws IOException {
    journal.save(row.toBuilder().state(state).decided(Optional.of(Instant.now())).build());
  }
}
