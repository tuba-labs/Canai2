package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.knowledge.KnowledgeBatch;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Decision;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Outcome;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Publication;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

@RequiredArgsConstructor
final class RepositoryMemorySuggestionService implements MemorySuggestionService {
  private final MemorySuggestionFiles files;
  private final MemoryService approved;
  private volatile Reviews reviews;

  private record Reviews(ReviewCounts counts, List<MemorySuggestionDbo> pending) {
  }

  @Override
  public synchronized KnowledgeSnapshot snapshot() throws IOException {
    return KnowledgeSnapshot.of(approved, files.knowledge().lessons())
        .withReviewedSummaries(files.list());
  }

  @Override
  public synchronized void validate(KnowledgeBatch batch) throws IOException {
    final KnowledgePublisher publisher = new KnowledgePublisher(files, approved);
    publisher.validate(batch, publisher.history());
  }

  @Override
  public synchronized TicketDbo beginManualTest(TicketGitRepoStorage store, TicketDbo ticket,
      KnowledgeBatch batch) throws IOException {
    synchronized (approved) {
      try {
        return new KnowledgePublisher(files, approved).beginManualTest(store, ticket, batch);
      } finally {
        approved.refreshCategories();
        refreshReviews();
      }
    }
  }

  @Override
  public synchronized void recover(TicketGitRepoStorage store) throws IOException {
    synchronized (approved) {
      for (final KnowledgePublicationDbo pending : files.knowledge().publications(false)) {
        if (pending.eligible(store)) {
          files.knowledge().publish(pending);
          approved.refreshCategories();
        }
      }
      refreshReviews();
    }
  }

  @Override
  public synchronized List<UUID> submitAll(List<MemoryProposal> proposals,
      Optional<TicketId> ticket) throws IOException {
    proposals.forEach(proposal -> proposal.validateAssignment(approved));
    final List<MemorySuggestionDbo> all = files.list();
    final Map<MemoryProposal, UUID> existing = new HashMap<>();
    // A retry may have a new exchange ID. Include both pending and completed reviews.
    if (ticket.isPresent()) {
      all.stream().filter(item -> item.ticket().equals(ticket))
          .forEach(item -> existing.put(item.proposal(), item.id()));
    }
    long latest = all.isEmpty() ? 0 : all.getLast().sequence();
    final List<UUID> ids = new ArrayList<>();
    for (final MemoryProposal proposal : proposals) {
      if (existing.containsKey(proposal)) {
        ids.add(existing.get(proposal));
        continue;
      }
      final UUID id = UUID.randomUUID();
      latest = Math.incrementExact(latest);
      files.save(new MemorySuggestionDbo(id, latest, ticket, proposal, Optional.empty(),
          Optional.empty()));
      existing.put(proposal, id);
      ids.add(id);
    }
    refreshReviews();
    return List.copyOf(ids);
  }

  @Override
  public synchronized Queue queue() throws IOException {
    final List<MemorySuggestionDbo> pending = pending();
    return new Queue(pending.size(), pending.stream().findFirst().map(this::review));
  }

  @Override
  public List<MemoryReview> pending(TicketId ticket) throws IOException {
    return reviews().pending().stream()
        .filter(item -> item.ticket().filter(ticket::equals).isPresent())
        .map(this::review).toList();
  }

  @Override
  public ReviewCounts reviewCounts() throws IOException {
    return reviews().counts();
  }

  private Reviews reviews() throws IOException {
    final Reviews snapshot = reviews;
    return snapshot == null ? loadReviews() : snapshot;
  }

  @Override
  public synchronized void refreshReviews() {
    try {
      reviews = readReviews();
    } catch (final IOException e) {
      // Preserve the last complete view through a failed refresh.
    }
  }

  private synchronized Reviews loadReviews() throws IOException {
    if (reviews == null) {
      reviews = readReviews();
    }
    return reviews;
  }

  private Reviews readReviews() throws IOException {
    final Map<TicketId, Counts> totals = new HashMap<>();
    final List<MemorySuggestionDbo> all = files.list();
    for (final MemorySuggestionDbo item : all) {
      item.ticket().ifPresent(ticket -> totals.merge(ticket,
          new Counts(item.decision().isPresent() ? 1 : 0, 1), Counts::plus));
    }
    final List<MemorySuggestionDbo> pending = all.stream()
        .filter(item -> item.decision().isEmpty()).toList();
    return new Reviews(new ReviewCounts(pending.size(), Map.copyOf(totals)), pending);
  }

  @Override
  public synchronized List<MemorySuggestionDbo> history() throws IOException {
    return files.list().stream().filter(item -> item.decision().isPresent())
        .sorted(Comparator.comparing(item -> item.decision().orElseThrow().timestamp(),
            Comparator.reverseOrder())).toList();
  }

  @Override
  public synchronized void reject(UUID id, Optional<TicketId> ticket) throws IOException {
    final MemorySuggestionDbo suggestion = requirePending(id, ticket);
    if (suggestion.publication().isPresent()) {
      throw new MemoryReviewConflict("Finish the saved decision for this suggestion.");
    }
    complete(suggestion, Outcome.REJECTED);
  }

  @Override
  public synchronized MemoryDbo preview(UUID id, Optional<TicketId> ticket, String revision,
      MemoryReview.Edit edit) throws IOException {
    final MemorySuggestionDbo suggestion = requirePending(id, ticket);
    if (suggestion.publication().isPresent()) {
      throw new MemoryReviewConflict("Finish the saved decision for this suggestion.");
    }
    return result(suggestion, revision, edit);
  }

  private MemoryDbo result(MemorySuggestionDbo suggestion, String revision,
      MemoryReview.Edit edit) {
    final MemoryReview review = review(suggestion);
    if (!review.revision().equals(revision)) {
      throw new MemoryReviewConflict("The saved entry changed. Review the current version.");
    }
    return review.result(edit);
  }

  @Override
  public synchronized void accept(UUID id, Optional<TicketId> ticket, String revision,
      MemoryReview.Edit edit) throws IOException {
    final MemorySuggestionDbo suggestion = requirePending(id, ticket);
    final Publication publication;
    if (suggestion.publication().isPresent()) {
      publication = suggestion.publication().orElseThrow();
    } else {
      publication = new Publication(revision, result(suggestion, revision, edit));
      files.save(suggestion.toBuilder().publication(Optional.of(publication)).build());
    }
    try {
      approved.saveReviewed(publication.result(), publication.revision());
    } catch (final MemoryReviewConflict e) {
      files.save(suggestion.toBuilder().publication(Optional.empty()).build());
      throw e;
    }
    complete(suggestion.toBuilder().publication(Optional.of(publication)).build(),
        Outcome.ACCEPTED);
  }

  private void complete(MemorySuggestionDbo suggestion, Outcome outcome) throws IOException {
    final Decision decision = new Decision(outcome, Instant.now());
    files.save(suggestion.toBuilder().decision(Optional.of(decision)).build());
    refreshReviews();
  }

  private MemoryReview review(MemorySuggestionDbo suggestion) {
    return new MemoryReview(suggestion, approved.find(suggestion.proposal().filename()));
  }

  private List<MemorySuggestionDbo> pending() throws IOException {
    return files.list().stream().filter(item -> item.decision().isEmpty()).toList();
  }

  private MemorySuggestionDbo requirePending(UUID id, Optional<TicketId> ticket)
      throws IOException {
    // Board reviews follow arrival order. A ticket can review any of its own pending items.
    return pending().stream()
        .filter(item -> ticket.isEmpty() || (item.ticket().equals(ticket) && item.id().equals(id)))
        .findFirst().filter(item -> item.id().equals(id))
        .orElseThrow(() -> new MemoryReviewConflict(
            "This proposal is no longer available. Refresh the review."));
  }
}
