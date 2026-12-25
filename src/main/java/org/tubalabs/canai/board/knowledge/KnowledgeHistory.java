package org.tubalabs.canai.board.knowledge;

import static org.tubalabs.canai.board.knowledge.KnowledgeChange.contentKey;

import java.util.List;
import org.tubalabs.canai.board.memories.MemoryProposal;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Outcome;
import org.tubalabs.canai.board.ticket.TicketId;

/** Review decisions and prior Lesson versions survive retries and later edits. */
public record KnowledgeHistory(List<MemorySuggestionDbo> reviews, List<LessonDbo> lessons) {
  public KnowledgeHistory {
    reviews = List.copyOf(reviews);
    lessons = List.copyOf(lessons);
  }

  public void checkLessons(KnowledgeBatch batch) {
    for (final KnowledgeChange change : batch.lessons()) {
      if (change instanceof KnowledgeChange.Write write
          && reviews.stream().filter(KnowledgeHistory::rejected)
          .anyMatch(review -> matches(write.content(), review.proposal().content()))) {
        throw new KnowledgeConflict("A rejected Product knowledge proposal cannot be a Lesson.");
      }
    }
  }

  public boolean submitted(TicketId ticket, KnowledgePlan.Product item) {
    final MemoryProposal proposal = item.proposal();
    return reviews.stream().filter(review -> !review.removal())
        .filter(review -> review.ticket().filter(ticket::equals).isPresent())
        .anyMatch(review -> review.proposal().equals(proposal)
            || (item.summary().isPresent()
                && matches(review.proposal().content(), proposal.content())
                && (proposal instanceof MemoryProposal.Create || rejected(review))));
  }

  private static boolean rejected(MemorySuggestionDbo review) {
    return !review.lesson() && !review.removal()
        && review.decision().map(MemorySuggestionDbo.Decision::outcome)
        .filter(Outcome.REJECTED::equals).isPresent();
  }

  public boolean submitted(LessonDbo lesson) {
    return lessons.stream().filter(saved -> saved.entryId().equals(lesson.entryId()))
        .anyMatch(saved -> saved.origin() != null
            && saved.origin().ticketId().equals(lesson.origin().ticketId())
            && saved.categories().equals(lesson.categories())
            && saved.summary().equals(lesson.summary())
            && matches(saved.content(), lesson.content()));
  }

  private static boolean matches(String first, String second) {
    return contentKey(first).equals(contentKey(second));
  }
}
