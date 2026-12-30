package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.knowledge.KnowledgeBatch;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.ProductFinding;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Decision;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Outcome;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Publication;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

@RequiredArgsConstructor
final class RepositoryMemorySuggestionService implements MemorySuggestionService {
  private final MemorySuggestionFiles files;
  private final RepositoryMemoryService approved;
  private final LessonService lessons;

  @Override
  public synchronized void propose(UUID exchange, KnowledgeRequest request) throws IOException {
    synchronized (approved) {
      approved.requireWritable();
      final List<MemorySuggestionDbo> all = approved.cache().reviews().all();
      if (all.stream().anyMatch(item -> item.id().equals(exchange))) {
        return;
      }
      final long sequence = all.isEmpty() ? 1 : Math.incrementExact(all.getLast().sequence());
      final MemoryProposal proposal = new MemoryProposal.Create(exchange + ".md",
          List.of(request.category()), request.content());
      save(new MemorySuggestionDbo(exchange, sequence, Optional.empty(), proposal, Optional.empty(),
          Optional.empty(), Optional.empty(), Optional.of(request.summary()), exchange,
          request.kind() == KnowledgeRequest.Kind.LESSON, Optional.empty()));
    }
  }

  @Override
  public synchronized void propose(UUID exchange, Map<UUID, String> revisions,
      List<KnowledgeChange> products, List<KnowledgeChange> lessons) throws IOException {
    synchronized (approved) {
      approved.requireWritable();
      approved.refresh();
      final ChatProposals batch = new ChatProposals(exchange, revisions, approved.cache());
      for (final MemorySuggestionDbo item : batch.resolve(products, lessons)) {
        save(item);
      }
    }
  }

  @Override
  public List<MemorySuggestionDbo> pendingChat(UUID exchange) {
    return approved.cache().reviews().pending().stream()
        .filter(item -> item.proposal() instanceof EntryProposal entry
            && entry.chatExchange().filter(exchange::equals).isPresent()).toList();
  }

  @Override
  public void decide(EntryDecision decision, TicketGitRepoStorage store) throws IOException {
    new EntryDecisions(approved, lessons, files, store).decide(decision);
  }

  @Override
  public void resolve(UUID id, ProductDecision decision, int factLimit, TicketGitRepoStorage store)
      throws IOException {
    new ProductDecisions(approved, files, store).apply(id, decision, factLimit);
  }

  @Override
  public ProductScope scope(String category, UUID id) {
    return ProductScope.from(approved.cache(), category, id);
  }

  @Override
  public synchronized int propose(ProductScope scope, List<ProductFinding> findings)
      throws IOException {
    synchronized (approved) {
      approved.requireWritable();
      final MemoryCache cache = approved.cache();
      final List<ProductFinding> additions = scope.additions(cache, findings);
      final List<MemorySuggestionDbo> reviews = cache.reviews().all();
      long sequence = reviews.isEmpty() ? 0 : reviews.getLast().sequence();
      for (final ProductFinding item : additions) {
        final UUID id = UUID.randomUUID();
        final MemoryProposal proposal = new MemoryProposal.Create(id + ".md",
            List.of(scope.id().toString()), item.content());
        final MemorySuggestionDbo.Evidence evidence = new MemorySuggestionDbo.Evidence(
            scope.name(), item.quote(), item.source(), item.justification());
        sequence = Math.incrementExact(sequence);
        save(new MemorySuggestionDbo(id, sequence, Optional.empty(), proposal, Optional.empty(),
            Optional.empty(), Optional.empty(), Optional.of(item.summary()), id, false,
            Optional.of(evidence)));
      }
      return additions.size();
    }
  }

  @Override
  public synchronized void refreshReviews() {
    try {
      approved.refreshReviews();
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Override
  public KnowledgeSnapshot snapshot() {
    return approved.cache().snapshot();
  }

  @Override
  public synchronized void validate(KnowledgeBatch batch) throws IOException {
    synchronized (approved) {
      refreshRemovals(batch);
      final KnowledgePublisher publisher = new KnowledgePublisher(files, approved);
      publisher.validate(batch, publisher.history());
    }
  }

  @Override
  public synchronized TicketDbo beginManualTest(TicketGitRepoStorage store, TicketDbo ticket,
      KnowledgeBatch batch) throws IOException {
    synchronized (approved) {
      refreshRemovals(batch);
      return new KnowledgePublisher(files, approved).beginManualTest(store, ticket, batch);
    }
  }

  private void refreshRemovals(KnowledgeBatch batch) throws IOException {
    if (batch.products().stream().anyMatch(KnowledgeChange.Remove.class::isInstance)
        || batch.lessons().stream().anyMatch(KnowledgeChange.Remove.class::isInstance)) {
      approved.requireWritable();
      approved.refresh();
    }
  }

  @Override
  public synchronized void refresh(TicketGitRepoStorage store) throws IOException {
    synchronized (approved) {
      approved.invalidate();
      approved.reload(eligible(store));
    }
  }

  @Override
  public synchronized void recover(TicketGitRepoStorage store) throws IOException {
    synchronized (approved) {
      final List<KnowledgePublicationDbo> pending = eligible(store);
      if (!pending.isEmpty() || approved.refreshRequired()) {
        approved.reload(pending);
      }
    }
  }

  private List<KnowledgePublicationDbo> eligible(TicketGitRepoStorage store) throws IOException {
    return files.knowledge().publications(false).stream().filter(item -> item.eligible(store))
        .toList();
  }

  @Override
  public synchronized List<UUID> submitAll(List<MemoryProposal> proposals,
      Optional<TicketId> ticket) throws IOException {
    synchronized (approved) {
      approved.requireWritable();
      proposals.forEach(proposal -> proposal.validateAssignment(approved));
      return submitValidated(proposals, ticket);
    }
  }

  private List<UUID> submitValidated(List<MemoryProposal> proposals, Optional<TicketId> ticket)
      throws IOException {
    final List<MemorySuggestionDbo> all = approved.cache().reviews().all();
    final Map<MemoryProposal, UUID> existing = new HashMap<>();
    // A retry may have a new exchange ID. Include both pending and completed reviews.
    if (ticket.isPresent()) {
      all.stream().filter(item -> item.ticket().equals(ticket))
          .forEach(item -> existing.put(item.proposal(), item.id()));
    }
    long latest = all.isEmpty() ? 0 : all.getLast().sequence();
    final List<UUID> ids = new ArrayList<>();
    final List<MemorySuggestionDbo> saved = new ArrayList<>(all);
    try {
      for (final MemoryProposal proposal : proposals) {
        if (existing.containsKey(proposal)) {
          ids.add(existing.get(proposal));
          continue;
        }
        final UUID id = UUID.randomUUID();
        latest = Math.incrementExact(latest);
        final MemorySuggestionDbo item = new MemorySuggestionDbo(id, latest, ticket, proposal,
            Optional.empty(), Optional.empty());
        files.save(item);
        saved.add(item);
        existing.put(proposal, id);
        ids.add(id);
      }
    } finally {
      // Each queue file commits independently. A retry must recognize the completed prefix.
      if (saved.size() > all.size()) {
        approved.publish(approved.cache().toBuilder().reviews(new ReviewCache(saved)).build());
      }
    }
    return List.copyOf(ids);
  }

  @Override
  public Queue queue() {
    final MemoryCache cache = approved.cache();
    final List<MemorySuggestionDbo> pending = cache.reviews().pending();
    return new Queue(pending.size(), pending.stream().findFirst().map(item -> review(cache, item)));
  }

  @Override
  public List<MemoryReview> pending() {
    final MemoryCache cache = approved.cache();
    return cache.reviews().pending().stream().map(item -> review(cache, item)).toList();
  }

  @Override
  public List<MemoryReview> pending(TicketId ticket) {
    final MemoryCache cache = approved.cache();
    return cache.reviews().pending().stream()
        .filter(item -> item.ticket().filter(ticket::equals).isPresent())
        .map(item -> review(cache, item)).toList();
  }

  @Override
  public ReviewCounts reviewCounts() {
    return approved.cache().reviews().counts();
  }

  @Override
  public List<MemorySuggestionDbo> history() {
    return approved.cache().reviews().history();
  }

  @Override
  public synchronized void reject(UUID id, Optional<TicketId> ticket) throws IOException {
    synchronized (approved) {
      final MemorySuggestionDbo suggestion = requirePending(id, ticket);
      if (suggestion.publication().isPresent()
          || suggestion.proposal() instanceof EntryProposal entry && entry.confirmed()) {
        throw new MemoryReviewConflict("Finish the saved decision for this suggestion.");
      }
      save(decided(suggestion, Outcome.REJECTED));
    }
  }

  @Override
  public synchronized MemoryDbo preview(UUID id, Optional<TicketId> ticket, String revision,
      MemoryReview.Edit edit) throws IOException {
    synchronized (approved) {
      final MemorySuggestionDbo suggestion = requirePending(id, ticket);
      if (suggestion.publication().isPresent()) {
        throw new MemoryReviewConflict("Finish the saved decision for this suggestion.");
      }
      if (suggestion.editableChatProduct(revision)) {
        if (!revision.isEmpty()) {
          approved.requireCurrentReview(suggestion);
          return approved.preview(suggestion.entryId(), revision, edit.body());
        }
        return new MemoryReview(suggestion, Optional.empty(), approved.cache().aliases())
            .result(edit);
      }
      return result(suggestion, revision, edit);
    }
  }

  private MemoryDbo result(MemorySuggestionDbo suggestion, String revision,
      MemoryReview.Edit edit) {
    if (suggestion.proposal() instanceof EntryProposal) {
      throw new MemoryReviewConflict("Confirm the specific proposed action.");
    }
    final MemoryReview review = review(approved.cache(), suggestion);
    if (!review.revision().equals(revision)) {
      throw new MemoryReviewConflict("The saved entry changed. Review the current version.");
    }
    if (suggestion.evidence().isPresent()
        && !approved.listCategories().containsAll(review.categories(false))) {
      throw new MemoryReviewConflict("This category is no longer available.");
    }
    if (edit.category().isPresent() && !edit.category().equals(review.categoryRequest())
        && !approved.listCategories().contains(edit.category().orElseThrow())) {
      throw new MemoryReviewConflict("Choose an available category before accepting.");
    }
    return review.result(edit);
  }

  @Override
  public synchronized void acceptAsLesson(UUID id, Optional<TicketId> ticket, String revision,
      MemoryReview.Edit edit) throws IOException {
    synchronized (approved) {
      final MemorySuggestionDbo item = requirePending(id, ticket);
      if (item.proposal() instanceof EntryProposal) {
        throw new MemoryReviewConflict("Confirm the specific proposed action.");
      }
      approved.requireCurrentReview(item);
      new LessonAcceptance(approved, lessons, files).accept(item, revision,
          () -> result(item, revision, edit));
    }
  }

  @Override
  public synchronized void accept(UUID id, Optional<TicketId> ticket, String revision,
      MemoryReview.Edit edit) throws IOException {
    synchronized (approved) {
      final MemorySuggestionDbo suggestion = requirePending(id, ticket);
      if (suggestion.asLesson()) {
        throw new MemoryReviewConflict("Finish saving the reviewed Lesson.");
      }
      final Publication publication;
      if (suggestion.publication().isPresent()) {
        publication = suggestion.publication().orElseThrow();
      } else {
        publication = new Publication(revision, result(suggestion, revision, edit), false);
        save(suggestion.toBuilder().publication(Optional.of(publication)).build());
      }
      final MemoryCache updated;
      try {
        if (suggestion.lesson()) {
          final MemoryDbo result = publication.result();
          lessons.saveReviewed(result.entryId(), suggestion.id(), result.memorySummary(),
              result.memory(), MemoryCategoryName.single(result.category()));
          updated = approved.cache();
        } else {
          updated = approved.writeReviewed(publication.result(), publication.revision());
        }
      } catch (final MemoryReviewConflict e) {
        save(suggestion.toBuilder().publication(Optional.empty()).build());
        throw e;
      }
      final MemorySuggestionDbo accepted = decided(suggestion.toBuilder()
          .publication(Optional.of(publication)).build(), Outcome.ACCEPTED);
      files.save(accepted);
      approved.publish(updated.toBuilder().reviews(updated.reviews().with(accepted)).build());
    }
  }

  private static MemorySuggestionDbo decided(MemorySuggestionDbo suggestion, Outcome outcome) {
    final Decision decision = new Decision(outcome, Instant.now());
    return suggestion.toBuilder().decision(Optional.of(decision)).build();
  }

  private void save(MemorySuggestionDbo suggestion) throws IOException {
    files.record(suggestion, approved);
  }

  private MemoryReview review(MemoryCache cache, MemorySuggestionDbo suggestion) {
    return new MemoryReview(suggestion, suggestion.lesson() ? Optional.empty()
        : approved.find(cache, suggestion.proposal().filename()),
        cache.aliases());
  }

  private MemorySuggestionDbo requirePending(UUID id, Optional<TicketId> ticket)
      throws IOException {
    approved.requireWritable();
    return approved.cache().reviews().pending().stream()
        .filter(item -> item.id().equals(id) && (ticket.isEmpty() || item.ticket().equals(ticket)))
        .findFirst()
        .orElseThrow(() -> new MemoryReviewConflict(
            "This proposal is no longer available. Refresh the review."));
  }
}
