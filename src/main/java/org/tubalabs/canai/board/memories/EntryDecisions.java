package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.knowledge.audit.AuditEntry;
import org.tubalabs.canai.board.memories.EntryDecision.Action;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Decision;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Outcome;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Publication;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Acquire the ticket checkpoint before the catalog monitor, as in Knowledge Audit. */
record EntryDecisions(RepositoryMemoryService products, LessonService lessons,
                      MemorySuggestionFiles files, TicketGitRepoStorage tickets) {
  void decide(EntryDecision decision) throws IOException {
    RepositoryMemoryService.forCheckout(products, tickets.checkout());
    if (decision.action() != Action.REMOVE) {
      apply(decision);
    } else if (!tickets.withStableMemoryLinks(() -> apply(decision))) {
      throw new MemoryReviewConflict("Tickets are being edited. Try again.");
    }
  }

  private boolean apply(EntryDecision decision) throws IOException {
    synchronized (products) {
      products.requireWritable();
      products.refresh();
      final MemorySuggestionDbo item = products.cache().reviews().pending().stream()
          .filter(decision::matches).findFirst().orElseThrow(() ->
              new MemoryReviewConflict("This proposal changed. Refresh the review."));
      final EntryProposal entry = (EntryProposal) item.proposal();
      if (decision.action() == Action.REJECT) {
        finish(item, Outcome.REJECTED);
      } else if (decision.action() == Action.REMOVE) {
        remove(item, entry);
      } else if (decision.action() == Action.LESSON) {
        new LessonAcceptance(products, lessons, files).accept(item, entry.revision(),
            () -> lessonDraft(entry, decision));
      } else {
        final Kind kind = item.lesson() ? Kind.LESSON : Kind.PRODUCT;
        new InvestigationKnowledge(products, lessons, products.suggestions(tickets.checkout()))
            .save(item.id(), entry.request(kind, decision.body()),
                entry.original().map(AuditEntry::id), entry.revision());
        finish(item, Outcome.ACCEPTED);
      }
      return true;
    }
  }

  private MemoryDbo lessonDraft(EntryProposal entry, EntryDecision decision) {
    final Optional<AuditEntry> original = entry.original();
    if (original.isPresent() && !original.get().equals(
        AuditEntry.entries(products.cache().snapshot()).get(original.get().id()))) {
      throw new MemoryReviewConflict("The entry changed. Reject this proposal and review again.");
    }
    final KnowledgeRequest request = entry.request(Kind.LESSON, decision.body());
    return MemoryDbo.draft(entry.filename(), List.of(request.category()), request.summary(),
        request.content());
  }

  private void remove(MemorySuggestionDbo item, EntryProposal entry) throws IOException {
    final AuditEntry original = entry.original().orElseThrow();
    final MemoryCache cache = products.cache();
    final AuditEntry current = AuditEntry.entries(cache.snapshot()).get(item.entryId());
    if (entry.confirmed() && current == null) {
      finish(item, Outcome.ACCEPTED);
      return;
    }
    if (!original.equals(current)) {
      throw new MemoryReviewConflict("The entry changed. Reject this proposal and review again.");
    }
    new EntryRemoval(tickets, products).requireRemovable(original, Optional.of(item.id()));
    // If the final receipt fails, only this confirmed decision can be completed on retry.
    final MemorySuggestionDbo confirmed = item.toBuilder()
        .proposal(entry.toBuilder().confirmed(true).build()).build();
    save(confirmed);
    if (original.product()) {
      products.deleteMemory(products.find(item.entryId()).orElseThrow());
    } else {
      lessons.delete(item.entryId());
    }
    finish(confirmed, Outcome.ACCEPTED);
  }

  private void finish(MemorySuggestionDbo item, Outcome outcome) throws IOException {
    final Decision decision = new Decision(outcome, Instant.now());
    final EntryProposal entry = (EntryProposal) item.proposal();
    if (outcome == Outcome.ACCEPTED && entry.productReplacement()) {
      final MemoryDbo result = products.find(item.entryId()).orElseThrow();
      final Publication publication = new Publication(entry.revision(), result, false);
      save(item.toBuilder().decision(Optional.of(decision))
          .publication(Optional.of(publication)).build());
    } else {
      save(item.toBuilder().decision(Optional.of(decision)).build());
    }
  }

  private void save(MemorySuggestionDbo item) throws IOException {
    files.record(item, products);
  }
}
