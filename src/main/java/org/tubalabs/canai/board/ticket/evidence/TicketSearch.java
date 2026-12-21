package org.tubalabs.canai.board.ticket.evidence;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.evidence.TicketSummary.Closure;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;

@RequiredArgsConstructor
public final class TicketSearch {
  private final TicketGitRepoStorage store;

  public record Page(List<TicketSummary> tickets, Optional<TicketId> nextAfter, int unavailable) {
  }

  public Page search(TicketFilter filter, Optional<TicketId> after, int limit) {
    if (limit < 1 || limit > 100) {
      throw new IllegalArgumentException("Invalid page size.");
    }
    final List<TicketSummary> found = new ArrayList<>();
    int unavailable = 0;
    for (final TicketId id : store.history().allIds()) {
      if (after.isPresent() && id.value().compareTo(after.get().value()) <= 0) {
        continue;
      }
      try {
        final Optional<TicketSummary> result = store.readConsistently(id, () -> match(id, filter));
        if (result.isPresent()) {
          if (found.size() == limit) {
            return new Page(List.copyOf(found), Optional.of(found.getLast().id()), unavailable);
          }
          found.add(result.get());
        }
      } catch (final TicketStorageException | NoSuchElementException e) {
        unavailable++;
      }
    }
    return new Page(List.copyOf(found), Optional.empty(), unavailable);
  }

  private Optional<TicketSummary> match(TicketId id, TicketFilter filter) {
    final TicketMetadata ticket = store.metadata(id);
    if (ticket.type() == TicketType.YOLO) {
      return Optional.empty();
    }
    if (filter.status().isPresent() && filter.status().get() != ticket.status()) {
      return Optional.empty();
    }
    final List<String> categories = categories(id);
    final Optional<String> selected = filter.category()
        .map(store.categories().aliases()::canonical);
    if (selected.isPresent() && categories.stream().noneMatch(name ->
        TicketFilter.matchesCategory(name, selected.orElseThrow()))) {
      return Optional.empty();
    }
    if (!filter.matchesText(id.value()) && !filter.matchesText(EvidenceText.safe(ticket.title()))
        && !filter.matchesText(EvidenceText.safe(store.description(id)))) {
      return Optional.empty();
    }
    return Optional.of(summary(ticket, categories));
  }

  List<String> categories(TicketId id) {
    return store.categories().list(id).stream().map(TicketMemoryCategoryDbo::categoryId)
        .map(EvidenceText::safe).sorted().toList();
  }

  TicketSummary summary(TicketMetadata ticket, List<String> categories) {
    final Closure closure = ticket.status() == TicketStatus.DONE
        ? TicketLifecycle.read(store, ticket).closure() : Closure.ACTIVE;
    return new TicketSummary(ticket.id(), EvidenceText.safe(ticket.title()), ticket.type(),
        ticket.status(), ticket.ticketSubState(), categories, ticket.completed(), closure);
  }
}
