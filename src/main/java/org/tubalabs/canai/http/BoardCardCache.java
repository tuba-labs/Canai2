package org.tubalabs.canai.http;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.memories.CategoryAliases;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Cache only display values. Commands always validate against the current ticket on disk. */
@Component
@RequiredArgsConstructor
final class BoardCardCache {
  private final ModelPricingService pricing;
  private final Map<Path, Map<TicketId, Entry>> boards = new ConcurrentHashMap<>();

  long pricingRevision() {
    return pricing.revision();
  }

  List<BoardCard> active(TicketGitRepoStorage repository) {
    final TicketGitRepoStorage store = repository.display();
    final Map<TicketId, Entry> cache = boards.computeIfAbsent(store.checkout(),
        ignored -> new ConcurrentHashMap<>());
    final Map<TicketId, UUID> active = store.activeRevisions();
    cache.keySet().retainAll(active.keySet());
    final List<BoardCard> cards = new ArrayList<>();
    final long rates = pricing.revision();
    final CategoryAliases aliases = store.categories().aliases();
    final TicketCostEstimator estimator = new TicketCostEstimator(pricing);
    active.forEach((id, revision) -> {
      try {
        final Entry cached = cache.get(id);
        final Entry entry = valid(cached, revision, rates, aliases) ? cached : cache.compute(id,
            (key, current) -> {
              if (valid(current, revision, rates, aliases)) {
                return current;
              }
              final BoardCard card = store.readSnapshot(key,
                  () -> BoardCard.read(store, store.metadata(key), estimator));
              return new Entry(revision, rates, aliases, card);
            });
        if (entry.card().ticket().completed().isEmpty()) {
          cards.add(entry.card());
        }
      } catch (final TicketDataException | NoSuchElementException unavailable) {
        // A scan can overlap deletion. Storage reports unreadable tickets in Problems.
        cache.remove(id);
      }
    });
    return List.copyOf(cards);
  }

  private static boolean valid(Entry entry, UUID revision, long rates, CategoryAliases aliases) {
    return entry != null && entry.revision().equals(revision) && entry.aliases().equals(aliases)
        && (entry.card().ticket().status() != TicketStatus.TEST || entry.rates() == rates);
  }

  private record Entry(UUID revision, long rates, CategoryAliases aliases, BoardCard card) {
  }
}
