package org.tubalabs.canai.board.memories;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.audit.AuditEntry;

/** A tested exchange may have waited for a restart before its marker could be published. */
final class RecoveryConflicts {
  private RecoveryConflicts() {
  }

  static Set<UUID> check(MemoryCache candidate, List<KnowledgePublicationDbo> recovered) {
    final Set<UUID> exchanges = recovered.stream().map(item -> item.origin().exchange())
        .collect(Collectors.toSet());
    final Set<UUID> blocked = new HashSet<>();
    final List<MemorySuggestionDbo> pending = candidate.reviews().pending();
    final Map<UUID, AuditEntry> entries = AuditEntry.entries(candidate.snapshot());
    for (final MemorySuggestionDbo review : pending) {
      if (!review.removal()) {
        continue;
      }
      final EntryProposal entry = (EntryProposal) review.proposal();
      final UUID target = review.entryId();
      candidate.lessons().base(target).filter(exchanges::contains).ifPresent(blocked::add);
      if (!entry.original().orElseThrow().equals(entries.get(target))) {
        review.origin().map(KnowledgeOrigin::exchange).ifPresent(blocked::add);
      }
      for (final MemorySuggestionDbo other : pending) {
        if (!other.id().equals(review.id()) && entry.conflicts(other)) {
          review.origin().map(KnowledgeOrigin::exchange).ifPresent(blocked::add);
          other.origin().map(KnowledgeOrigin::exchange).ifPresent(blocked::add);
        }
      }
    }
    blocked.retainAll(exchanges);
    return blocked;
  }
}
