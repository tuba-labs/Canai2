package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Decision;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Outcome;
import org.tubalabs.canai.board.memories.ProductDecision.Action;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Take the ticket checkpoint before the catalog lock for either destructive decision. */
record ProductDecisions(RepositoryMemoryService products, MemorySuggestionFiles files,
                        TicketGitRepoStorage tickets) {
  void apply(UUID id, ProductDecision decision, int limit) throws IOException {
    RepositoryMemoryService.forCheckout(products, tickets.checkout());
    if (!decision.deletes()) {
      resolve(id, decision, limit);
    } else if (!tickets.withStableMemoryLinks(() -> resolve(id, decision, limit))) {
      throw new MemoryReviewConflict("Tickets are being edited. Try again.");
    }
  }

  private boolean resolve(UUID id, ProductDecision request, int limit) throws IOException {
    synchronized (products) {
      products.requireWritable();
      products.refresh();
      final MemoryCache cache = products.cache();
      final MemorySuggestionDbo item = cache.reviews().pending().stream()
          .filter(candidate -> candidate.id().equals(id)).findFirst().orElseThrow(() ->
              new MemoryReviewConflict("This proposal is no longer pending. Refresh the review."));
      final MemoryReview review = new MemoryReview(item, products.find(item.proposal().filename()),
          cache.aliases());
      request.validate(review);
      if (request.deletes()) {
        final MemoryDbo saved = review.saved().orElseThrow();
        new EntryRemoval(tickets, products).requireRemovable(saved.entryId(),
            Optional.of(saved.memoryId()), Optional.of(id));
      }
      final boolean split = request.action() != Action.DELETE;
      final Optional<UUID> batch = split ? Optional.of(UUID.randomUUID()) : Optional.empty();
      final List<MemorySuggestionDbo> facts = split ? new FactProposals(cache, review, limit)
          .create(batch.orElseThrow(), request.facts()) : List.of();
      final Decision decision = new Decision(split ? Outcome.SPLIT : Outcome.REJECTED,
          Instant.now(), batch, review.saved(), request.deletes());
      final MemorySuggestionDbo closed = item.toBuilder().decision(Optional.of(decision)).build();
      final List<MemorySuggestionDbo> updated = new ArrayList<>(cache.reviews().all());
      updated.remove(item);
      updated.add(closed);
      updated.addAll(facts);
      for (final MemorySuggestionDbo fact : facts) {
        files.save(fact);
      }
      products.requireCurrentReview(item);
      products.finishReview(closed, new ReviewCache(updated));
      return true;
    }
  }
}
