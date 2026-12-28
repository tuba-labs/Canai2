package org.tubalabs.canai.board.memories;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.KnowledgePlan;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.knowledge.audit.AuditEntry;

/** Decide under the publication lock so a review queued during implementation also wins. */
record TicketSuggestions(List<KnowledgePlan.Product> products, List<LessonDbo> lessons,
                         List<EntryProposal> removals, Optional<String> notice) {
  static TicketSuggestions select(KnowledgePlan plan, KnowledgeOrigin origin,
      List<MemorySuggestionDbo> pending) {
    final Map<UUID, String> skipped = new LinkedHashMap<>();
    final List<EntryProposal> removals = plan.removals();
    final Set<UUID> targets = plan.targets();
    for (final MemorySuggestionDbo item : pending) {
      if (item.removal() && targets.contains(item.entryId())) {
        skipped.put(item.entryId(), item.summary().orElse("a knowledge entry"));
      }
      for (final EntryProposal removal : removals) {
        if (removal.conflicts(item)) {
          final AuditEntry entry = removal.original().orElseThrow();
          skipped.put(entry.id(), entry.summary());
        }
      }
    }
    final Optional<String> notice = skipped.isEmpty() ? Optional.empty() : Optional.of(
        "Canai kept the pending review for " + String.join(", ", skipped.values())
            + " and skipped conflicting suggestions from this ticket.");
    return new TicketSuggestions(
        plan.products().stream().filter(item -> !skipped.containsKey(item.entryId())).toList(),
        plan.lessons(origin).stream().filter(item -> !skipped.containsKey(item.entryId())).toList(),
        removals.stream().filter(item -> !skipped.containsKey(item.original().get().id())).toList(),
        notice);
  }
}
