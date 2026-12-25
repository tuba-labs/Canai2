package org.tubalabs.canai.board.knowledge;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.tubalabs.canai.board.memories.MemoryProposal;
import org.tubalabs.canai.board.ticket.TicketId;

/** Resolves the same write-once implementation exchange before and after integration. */
public record KnowledgeBatch(TicketId ticketId, UUID exchange, Map<UUID, String> revisions,
                             List<KnowledgeChange> products, List<KnowledgeChange> lessons,
                             List<MemoryProposal> legacy) {
  public KnowledgeBatch {
    KnowledgeChange.validateBatch(products, lessons);
    revisions = Map.copyOf(revisions);
    products = List.copyOf(products);
    lessons = List.copyOf(lessons);
    legacy = List.copyOf(legacy);
    if (!legacy.isEmpty() && (!products.isEmpty() || !lessons.isEmpty())) {
      throw new KnowledgeConflict("Legacy and current implementation formats cannot be mixed.");
    }
  }

  public boolean isEmpty() {
    return products.isEmpty() && lessons.isEmpty() && legacy.isEmpty();
  }

  public KnowledgePlan resolve(KnowledgeSnapshot snapshot) {
    return new KnowledgePlan(this, snapshot);
  }
}
