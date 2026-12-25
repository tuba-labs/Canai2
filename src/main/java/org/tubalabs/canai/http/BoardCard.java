package org.tubalabs.canai.http;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.board.data.ManualTestHookCoverage;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOriginDbo;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.MergeRetries;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.subtask.SubtaskSummary;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

/** Cached ticket data. Live progress, reviews and dependency decisions stay separate. */
record BoardCard(TicketMetadata ticket, Instant activity, String description,
                 List<TicketMemoryCategoryDbo> categories,
                 Optional<TicketAttentionView> attention, Optional<ManualTestCard> manual,
                 Optional<TicketMergeDbo> tested,
                 Dependencies dependencies, TicketRepairView repair, Optional<String> mergeRetry,
                 Optional<RetrySelection> retry, boolean batchEligible,
                 Optional<SubtaskSummary> subtasks, Optional<SequentialTiming> implementation,
                 Optional<UUID> paused) {
  static BoardCard read(TicketGitRepoStorage store, TicketMetadata ticket,
      TicketCostEstimator estimator) {
    final Optional<TicketAttentionView> attention = attention(store, ticket);
    final Optional<RetrySelection> retry = attention.flatMap(view -> retry(store, ticket));
    return new BoardCard(ticket, store.lastActivity(ticket.id()).toInstant(),
        store.description(ticket.id()),
        store.categories().list(ticket.id()), attention,
        manual(store, ticket, estimator),
        ManualTestHookCoverage.tested(store, ticket), dependencies(store, ticket.id()),
        TicketRepairView.read(store, ticket, Optional.empty()),
        new MergeRetries(store).progress(ticket),
        retry, retry.filter(item -> item.batchEligible(store, ticket)).isPresent(),
        ticket.type() == TicketType.SEQUENTIAL
            ? Optional.of(new SubtaskSummary(store.subtasks().progress(ticket.id())))
            : Optional.empty(),
        SequentialTiming.read(store, ticket),
        attention.isEmpty() && ticket.status() == TicketStatus.RUNNING
            ? store.pausedExchange(ticket.id()) : Optional.empty());
  }

  private static Optional<RetrySelection> retry(TicketGitRepoStorage store, TicketMetadata ticket) {
    try {
      return RetrySelection.current(store, ticket);
    } catch (final TicketDataException unavailable) {
      return Optional.empty();
    }
  }

  Optional<CardTint> color(Map<String, ? extends CardTint> defaults) {
    if (ticket.color().isPresent() || defaults.isEmpty()) {
      return ticket.color().map(color -> color);
    }
    return categories.stream()
        .sorted(Comparator.comparing(TicketMemoryCategoryDbo::timestamp)
            .thenComparing(link -> MemoryCategoryName.key(link.categoryId())))
        .<CardTint>map(link -> defaults.get(MemoryCategoryName.key(link.categoryId())))
        .filter(Objects::nonNull).findFirst();
  }

  record Dependencies(List<TicketId> ids, boolean needsCheck, Optional<UUID> creation) {
  }

  private static Dependencies dependencies(TicketGitRepoStorage store, TicketId id) {
    try {
      final List<TicketId> ids = store.dependencies().list(id);
      final List<TicketOriginDbo> origins = store.origins().requireAll(id);
      final boolean needsCheck = !ids.isEmpty()
          || origins.stream().anyMatch(o -> o.batch().isPresent());
      return new Dependencies(ids, needsCheck,
          origins.stream().flatMap(origin -> origin.creation().stream()).findFirst());
    } catch (final TicketDataException e) {
      // Let DependencyGate report invalid links on the card.
      return new Dependencies(List.of(), true, Optional.empty());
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
