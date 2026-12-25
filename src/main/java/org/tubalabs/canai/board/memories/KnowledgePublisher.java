package org.tubalabs.canai.board.memories;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeBatch;
import org.tubalabs.canai.board.knowledge.KnowledgeConflict;
import org.tubalabs.canai.board.knowledge.KnowledgeHistory;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.KnowledgePlan;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.knowledge.audit.AuditEntry;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

/** Called with the review and approved catalog locks held, in that order. */
record KnowledgePublisher(MemorySuggestionFiles files, RepositoryMemoryService approved) {
  KnowledgePlan validate(KnowledgeBatch batch, KnowledgeHistory history) throws IOException {
    approved.requireWritable();
    history.checkLessons(batch);
    batch.legacy().forEach(proposal -> proposal.validateAssignment(approved));
    final KnowledgePlan plan = batch.resolve(approved.cache().snapshot());
    final List<EntryProposal> removals = plan.removals();
    for (final MemorySuggestionDbo item : approved.cache().reviews().pending()) {
      if (item.removal() && plan.targets().contains(item.entryId())
          || removals.stream().anyMatch(entry -> entry.conflicts(item))) {
        throw new KnowledgeConflict("Conflicting pending knowledge proposal " + item.entryId());
      }
    }
    return plan;
  }

  KnowledgeHistory history() {
    final MemoryCache cache = approved.cache();
    return new KnowledgeHistory(cache.reviews().all(), cache.lessons().list());
  }

  TicketDbo beginManualTest(TicketGitRepoStorage store, TicketDbo ticket, KnowledgeBatch batch)
      throws IOException {
    final TicketMergeDbo merge = store.merges().find(ticket.id(), TicketMergeDbo.key(ticket.id()))
        .filter(item -> item.ticketId().equals(batch.ticketId())
            && item.knowledgeExchange().filter(batch.exchange()::equals).isPresent()
            && (item.verified().isPresent() || item.reviewOnly())).orElseThrow();
    final KnowledgeOrigin origin = new KnowledgeOrigin(ticket.id(), batch.exchange(),
        merge.source());
    final KnowledgeFiles knowledge = files.knowledge();
    final MemoryCache cache = approved.cache();
    final List<KnowledgePublicationDbo> published = new ArrayList<>(cache.publications());
    if (published.stream().anyMatch(item -> item.origin().exchange().equals(batch.exchange()))) {
      throw new KnowledgeConflict("This implementation exchange has already been published.");
    }
    final KnowledgeHistory history = history();
    final KnowledgePlan plan = validate(batch, history);
    final long order = published.isEmpty() ? 1 : Math.incrementExact(published.getLast().order());
    final KnowledgePublicationDbo publication = new KnowledgePublicationDbo(origin,
        ticket.responseVersion() + 1, merge.verified().orElse(merge.source()), order);
    final List<MemorySuggestionDbo> reviews = saveReviews(plan, history, origin);
    final List<LessonDbo> lessons = plan.lessons(origin).stream()
        .filter(lesson -> !history.submitted(lesson)).toList();
    final CategoryAliases index = approved.allocate(lessons.stream()
        .flatMap(lesson -> lesson.categories().stream()).toList());
    for (final LessonDbo lesson : lessons) {
      knowledge.save(lesson.toBuilder().categories(index.references(lesson.categories())).build());
    }
    published.add(publication);
    final MemoryCache replacement = cache.toBuilder().aliases(index).publications(published)
        .reviews(new ReviewCache(reviews)).lessons(cache.lessons().published(lessons)).build();
    knowledge.prepare(publication);
    final TicketDbo saved = store.beginManualTest(ticket);
    if (!publication.eligible(store)) {
      throw new KnowledgeConflict("The tested implementation changed before publication.");
    }
    knowledge.publish(publication);
    approved.publish(replacement);
    return saved;
  }

  private List<MemorySuggestionDbo> saveReviews(KnowledgePlan plan, KnowledgeHistory history,
      KnowledgeOrigin origin) throws IOException {
    final List<MemorySuggestionDbo> reviews = new ArrayList<>(history.reviews());
    long sequence = history.reviews().isEmpty() ? 0 : history.reviews().getLast().sequence();
    int index = 0;
    for (final KnowledgePlan.Product item : plan.products()) {
      final String key = origin.exchange() + ":" + index++;
      if (!history.submitted(origin.ticketId(), item)) {
        final UUID id = UUID.nameUUIDFromBytes(key.getBytes(UTF_8));
        sequence = Math.incrementExact(sequence);
        final MemorySuggestionDbo suggestion = new MemorySuggestionDbo(id, sequence,
            Optional.of(origin.ticketId()),
            item.proposal(), Optional.empty(), Optional.empty(), Optional.of(origin),
            item.summary(), item.entryId());
        files.save(suggestion);
        reviews.add(suggestion);
      }
    }
    for (final EntryProposal removal : plan.removals()) {
      final AuditEntry original = removal.original().orElseThrow();
      final String key = origin.exchange() + ":remove:" + original.id();
      final UUID id = UUID.nameUUIDFromBytes(key.getBytes(UTF_8));
      sequence = Math.incrementExact(sequence);
      final MemorySuggestionDbo suggestion = new MemorySuggestionDbo(id, sequence,
          Optional.of(origin.ticketId()), removal, Optional.empty(), Optional.empty(),
          Optional.of(origin), Optional.of(original.summary()), original.id(), !original.product(),
          Optional.empty());
      files.save(suggestion);
      reviews.add(suggestion);
    }
    return reviews;
  }
}
