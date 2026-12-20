package org.tubalabs.canai.board.memories;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeBatch;
import org.tubalabs.canai.board.knowledge.KnowledgeConflict;
import org.tubalabs.canai.board.knowledge.KnowledgeHistory;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.KnowledgePlan;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

/** Called with the review and approved catalog locks held, in that order. */
record KnowledgePublisher(MemorySuggestionFiles files, MemoryService approved) {
  KnowledgePlan validate(KnowledgeBatch batch, KnowledgeHistory history) throws IOException {
    approved.refresh();
    history.checkLessons(batch);
    batch.legacy().forEach(proposal -> proposal.validateAssignment(approved));
    return batch.resolve(KnowledgeSnapshot.of(approved, history.lessons()));
  }

  KnowledgeHistory history() throws IOException {
    return new KnowledgeHistory(files.list(), files.knowledge().lessons());
  }

  TicketDbo beginManualTest(TicketGitRepoStorage store, TicketDbo ticket, KnowledgeBatch batch)
      throws IOException {
    final TicketMergeDbo merge = store.merges().find(ticket.id(), TicketMergeDbo.key(ticket.id()))
        .filter(item -> item.ticketId().equals(batch.ticketId())
            && item.knowledgeExchange().filter(batch.exchange()::equals).isPresent()
            && item.verified().isPresent()).orElseThrow();
    final KnowledgeOrigin origin = new KnowledgeOrigin(ticket.id(), batch.exchange(),
        merge.source());
    final KnowledgeFiles knowledge = files.knowledge();
    final List<KnowledgePublicationDbo> published = knowledge.publications(true);
    if (published.stream().anyMatch(item -> item.origin().exchange().equals(batch.exchange()))) {
      throw new KnowledgeConflict("This implementation exchange has already been published.");
    }
    final KnowledgeHistory history = history();
    final KnowledgePlan plan = validate(batch, history);
    final long order = published.isEmpty() ? 1 : Math.incrementExact(published.getLast().order());
    final KnowledgePublicationDbo publication = new KnowledgePublicationDbo(origin,
        ticket.responseVersion() + 1, merge.verified().orElseThrow(), order);
    saveReviews(plan, history, origin);
    for (final LessonDbo lesson : plan.lessons(origin)) {
      if (!history.submitted(lesson)) {
        knowledge.save(lesson);
      }
    }
    knowledge.prepare(publication);
    final TicketDbo saved = store.beginManualTest(ticket);
    if (!publication.eligible(store)) {
      throw new KnowledgeConflict("The tested implementation changed before publication.");
    }
    knowledge.publish(publication);
    return saved;
  }

  private void saveReviews(KnowledgePlan plan, KnowledgeHistory history, KnowledgeOrigin origin)
      throws IOException {
    long sequence = history.reviews().isEmpty() ? 0 : history.reviews().getLast().sequence();
    int index = 0;
    for (final KnowledgePlan.Product item : plan.products()) {
      final String key = origin.exchange() + ":" + index++;
      if (!history.submitted(origin.ticketId(), item)) {
        final UUID id = UUID.nameUUIDFromBytes(key.getBytes(UTF_8));
        sequence = Math.incrementExact(sequence);
        files.save(new MemorySuggestionDbo(id, sequence, Optional.of(origin.ticketId()),
            item.proposal(), Optional.empty(), Optional.empty(), Optional.of(origin),
            item.summary(), item.entryId()));
      }
    }
  }
}
