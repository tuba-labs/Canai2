package org.tubalabs.canai.board.ticket.evidence;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;

@RequiredArgsConstructor
public final class TicketSearch {
  private final TicketGitRepoStorage store;

  public record Page(List<TicketSummary> tickets, Optional<TicketId> nextAfter, int unavailable,
                     boolean partial) {
  }

  public Page search(TicketFilter filter, Optional<TicketId> after, int limit) {
    if (limit < 1 || limit > 100) {
      throw new IllegalArgumentException("Invalid page size.");
    }
    final TicketGitRepoStorage display = store.display();
    final List<TicketSummary> found = new ArrayList<>();
    Optional<TicketId> next = Optional.empty();
    int unavailable = 0;
    for (final TicketId id : display.cachedIds()) {
      if (after.isPresent() && id.value().compareTo(after.get().value()) <= 0) {
        continue;
      }
      try {
        final Optional<TicketSummary> result = match(display, id, filter);
        if (result.isEmpty()) {
          continue;
        }
        if (found.size() == limit) {
          next = Optional.of(found.getLast().id());
          break;
        }
        found.add(result.orElseThrow());
      } catch (final TicketStorageException | NoSuchElementException e) {
        unavailable++;
      }
    }
    return new Page(List.copyOf(found), next, unavailable,
        display.displayIncomplete() || unavailable > 0);
  }

  private Optional<TicketSummary> match(TicketGitRepoStorage display, TicketId id,
      TicketFilter filter) {
    final TicketMetadata ticket = display.metadata(id);
    if (ticket.type() == TicketType.YOLO) {
      return Optional.empty();
    }
    if (filter.status().isPresent() && filter.status().get() != ticket.status()) {
      return Optional.empty();
    }
    final List<String> categories = TicketSummary.categories(display, id);
    final Optional<String> selected = filter.category()
        .map(display.categories().aliases()::canonical);
    if (selected.isPresent() && categories.stream().noneMatch(name ->
        TicketFilter.matchesCategory(name, selected.orElseThrow()))) {
      return Optional.empty();
    }
    if (!filter.matchesText(id.value()) && !filter.matchesText(EvidenceText.safe(ticket.title()))
        && !filter.matchesText(EvidenceText.safe(display.description(id)))) {
      return Optional.empty();
    }
    return Optional.of(TicketSummary.read(display, ticket, categories));
  }
}
