package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Publication;
import org.tubalabs.canai.board.ticket.TicketId;

@RequiredArgsConstructor
final class RepositoryMemorySuggestionService implements MemorySuggestionService {
  private final MemorySuggestionFiles files;
  private final MemoryService approved;

  @Override
  public synchronized UUID submit(MemoryProposal proposal, Optional<TicketId> ticket)
      throws IOException {
    proposal.validateCategories();
    final long latest = files.list().stream().mapToLong(MemorySuggestionDbo::sequence)
        .max().orElse(0);
    final UUID id = UUID.randomUUID();
    files.save(new MemorySuggestionDbo(id, Math.incrementExact(latest), ticket, proposal,
        Optional.empty()));
    return id;
  }

  @Override
  public synchronized Queue queue() throws IOException {
    final List<MemorySuggestionDbo> pending = files.list();
    return new Queue(pending.size(), pending.stream().findFirst().map(this::review));
  }

  @Override
  public synchronized void reject(UUID id) throws IOException {
    final MemorySuggestionDbo suggestion = requireNext(id);
    if (suggestion.publication().isPresent()) {
      throw new MemoryReviewConflict("Finish the saved decision for this suggestion.");
    }
    files.remove(id);
  }

  @Override
  public synchronized void accept(UUID id, String revision, MemoryReview.Edit edit)
      throws IOException {
    final MemorySuggestionDbo suggestion = requireNext(id);
    final Publication publication;
    if (suggestion.publication().isPresent()) {
      publication = suggestion.publication().orElseThrow();
    } else {
      final MemoryReview review = review(suggestion);
      if (!review.revision().equals(revision)) {
        throw new MemoryReviewConflict("The saved memory changed. Review the current version.");
      }
      publication = new Publication(revision, review.result(edit));
      files.save(suggestion.toBuilder().publication(Optional.of(publication)).build());
    }
    try {
      approved.saveReviewed(publication.result(), publication.revision());
    } catch (final MemoryReviewConflict e) {
      files.save(suggestion.toBuilder().publication(Optional.empty()).build());
      throw e;
    }
    files.remove(id);
  }

  private MemoryReview review(MemorySuggestionDbo suggestion) {
    return new MemoryReview(suggestion, approved.find(suggestion.proposal().filename()));
  }

  private MemorySuggestionDbo requireNext(UUID id) throws IOException {
    return files.list().stream().findFirst().filter(suggestion -> suggestion.id().equals(id))
        .orElseThrow(() -> new MemoryReviewConflict(
            "The review queue changed. Open the next item."));
  }
}
