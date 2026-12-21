package org.tubalabs.canai.http;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.app.board.data.ManualTestHookCoverage;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.MergeRetries;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

/** Cached ticket data. Live progress, reviews and dependency decisions stay separate. */
record BoardCard(TicketMetadata ticket, Instant activity, String description,
                 List<TicketMemoryCategoryDbo> categories,
                 Optional<TicketAttentionView> attention, Optional<ManualTestCard> manual,
                 Optional<TicketMergeDbo> tested,
                 boolean checkDependencies, TicketRepairView repair, Optional<String> mergeRetry) {
  static BoardCard read(TicketGitRepoStorage store, TicketMetadata ticket,
      TicketCostEstimator estimator) {
    return new BoardCard(ticket, store.lastActivity(ticket.id()).toInstant(),
        store.description(ticket.id()),
        store.categories().list(ticket.id()), attention(store, ticket),
        manual(store, ticket, estimator),
        ManualTestHookCoverage.tested(store, ticket), needsCheck(store, ticket),
        TicketRepairView.read(store, ticket), new MergeRetries(store).progress(ticket));
  }

  private static boolean needsCheck(TicketGitRepoStorage store, TicketMetadata ticket) {
    try {
      return store.origins().requireAll(ticket.id()).stream().anyMatch(o -> o.batch().isPresent())
          || !store.dependencies().list(ticket.id()).isEmpty();
    } catch (final TicketDataException e) {
      // Let DependencyGate report invalid links on the card.
      return true;
    }
  }

  private static Optional<TicketAttentionView> attention(TicketGitRepoStorage store,
      TicketMetadata ticket) {
    if (ticket.status() != TicketStatus.RUNNING) {
      return Optional.empty();
    }
    try {
      return TicketAttentionView.onBoard(store, ticket);
    } catch (final TicketDataException e) {
      return Optional.of(TicketAttentionView.unreadable(ticket));
    }
  }

  private static Optional<ManualTestCard> manual(TicketGitRepoStorage store, TicketMetadata ticket,
      TicketCostEstimator estimator) {
    if (ticket.status() != TicketStatus.TEST) {
      return Optional.empty();
    }
    try {
      return Optional.of(ManualTestCard.read(store, ticket, estimator));
    } catch (final TicketDataException e) {
      return Optional.empty();
    }
  }
}
