package org.tubalabs.canai.board.memories;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;

/** Validate the entire split before staging any independent proposal. */
record FactProposals(MemoryCache cache, MemoryReview review, int limit) {
  List<MemorySuggestionDbo> create(UUID split, List<String> facts) {
    final MemorySuggestionDbo source = review.suggestion();
    final String category = MemoryCategoryName.single(review.categories(true));
    if (source.evidence().isPresent() && !cache.categories().contains(category)) {
      throw new MemoryReviewConflict("This category is no longer available.");
    }
    final List<String> categories = List.of(cache.aliases().reference(category));
    final Set<String> known = ProductScope.knownContent(cache);
    final List<MemorySuggestionDbo> proposals = new ArrayList<>();
    long sequence = cache.reviews().all().getLast().sequence();
    for (final String fact : facts) {
      final String field = "fact" + proposals.size();
      final MemoryDbo draft = MemoryDbo.preview(fact);
      final String body = draft.memory();
      final String key = KnowledgeChange.contentKey(body);
      if (key.isBlank() || !draft.fitsFact(limit)) {
        throw new InvalidSetting(field, "Enter a fact of up to " + limit + " characters.");
      }
      if (!known.add(key)) {
        throw new InvalidSetting(field, "This text duplicates knowledge, a proposal or a draft.");
      }
      final UUID id = UUID.randomUUID();
      final MemoryProposal proposal = new MemoryProposal.Create(id + ".md", categories, body);
      sequence = Math.incrementExact(sequence);
      proposals.add(new MemorySuggestionDbo(id, sequence, source.ticket(), proposal,
          Optional.empty(), Optional.empty(), source.origin(), Optional.empty(), id, false,
          source.evidence(), Optional.of(split)));
    }
    return List.copyOf(proposals);
  }
}
