package org.tubalabs.canai.board.memories;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.knowledge.KnowledgeConflict;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.knowledge.audit.AuditEntry;

/** Resolve every target before queuing any part of the answer. */
record ChatProposals(UUID exchange, Map<UUID, String> revisions, MemoryCache cache) {
  List<MemorySuggestionDbo> resolve(List<KnowledgeChange> products, List<KnowledgeChange> lessons) {
    KnowledgeChange.validateBatch(products, lessons);
    final List<MemorySuggestionDbo> result = new ArrayList<>();
    final Map<UUID, AuditEntry> entries = AuditEntry.entries(cache.snapshot());
    final List<MemorySuggestionDbo> reviews = cache.reviews().all();
    long sequence = reviews.isEmpty() ? 0 : reviews.getLast().sequence();
    for (final Kind kind : Kind.values()) {
      final boolean lesson = kind == Kind.LESSON;
      int index = 0;
      for (final KnowledgeChange change : lesson ? lessons : products) {
        final String key = exchange + ":" + kind + ":" + index++;
        final UUID id = UUID.nameUUIDFromBytes(key.getBytes(UTF_8));
        final UUID target = switch (change) {
          case KnowledgeChange.Create ignored -> id;
          case KnowledgeChange.Update update -> update.entryId();
          case KnowledgeChange.Remove removal -> removal.entryId();
        };
        final EntryProposal proposal = EntryProposal.resolve(cache.snapshot(), entries,
            Optional.of(exchange), target, kind, change, revisions);
        if (cache.reviews().pending().stream().anyMatch(proposal::conflicts)
            || result.stream().anyMatch(item -> item.entryId().equals(target))
            || reviews.stream().anyMatch(item -> item.id().equals(id))) {
          throw new KnowledgeConflict("Conflicting knowledge proposal " + target);
        }
        sequence = Math.incrementExact(sequence);
        result.add(new MemorySuggestionDbo(id, sequence, Optional.empty(), proposal,
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(proposal.summary()),
            target, lesson, Optional.empty()));
      }
    }
    return List.copyOf(result);
  }
}
