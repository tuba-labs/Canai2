package org.tubalabs.canai.board.investigation;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOriginDbo;
import org.tubalabs.canai.board.ticket.TicketWork;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Resolve actual allocations even if the process stopped before updating a receipt. */
final class PromotionTargets {
  private final Map<UUID, TicketOriginDbo> origins = new HashMap<>();
  private final UUID investigation;

  // Fresh automatic batches have new receipt IDs. Read just the referenced earlier origins.
  PromotionTargets(TicketGitRepoStorage tickets, UUID investigation,
      Iterable<PromotionDbo> previous) {
    this.investigation = investigation;
    for (final PromotionDbo receipt : previous) {
      tickets.origins().find(receipt.ticketId(), receipt.id())
          .filter(origin -> TicketWork.supported(tickets.metadata(origin.ticketId()).type()))
          .ifPresent(origin -> origins.put(receipt.id(), origin));
      resolve(receipt, Optional.empty());
    }
  }

  PromotionTargets(TicketGitRepoStorage tickets, UUID investigation) {
    this.investigation = investigation;
    for (final TicketId id : tickets.history().allIds()) {
      for (final TicketOriginDbo origin : tickets.origins().requireAll(id)) {
        if (origins.put(origin.id(), origin) != null
            || !TicketWork.supported(tickets.metadata(id).type())) {
          throw new InvestigationConflict("Resolve conflicting ticket origins before resuming.");
        }
      }
    }
  }

  Optional<TicketId> resolve(PromotionDbo receipt, Optional<UUID> batch) {
    final TicketOriginDbo origin = origins.get(receipt.id());
    if (origin == null) {
      if (!receipt.published()) {
        return Optional.empty();
      }
      throw new InvestigationConflict("Restore missing ticket " + receipt.ticketId()
          + " or remove the link to proposal " + receipt.number() + ".");
    }
    if (!origin.investigationId().equals(investigation)
        || receipt.published() && !origin.ticketId().equals(receipt.ticketId())
        || batch.isPresent() && !origin.batch().equals(batch)) {
      throw new InvestigationConflict("Review conflicting ticket receipt " + receipt.number());
    }
    return Optional.of(origin.ticketId());
  }
}
