package org.tubalabs.canai.http;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.OwnershipAcquired;

@RestController
@RequiredArgsConstructor
@Slf4j
class NavigationCounts {
  private final BoardBaseService boards;
  private final BoardActivity activity;
  private final BoardController controller;
  private final BoardCardCache cards;
  private final BoardOverviewCache overviews;
  private final Map<String, Cached> cache = new ConcurrentHashMap<>();

  private record Cached(BoardPlacement.Revision revision, BoardCounts counts) {
  }

  @EventListener(OwnershipAcquired.class)
  void clear() {
    cache.clear();
  }

  @GetMapping("/board-counts")
  ResponseEntity<Map<String, BoardCounts>> counts() throws IOException {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(snapshot(boards.list()));
  }

  LiveView subscribe() throws IOException {
    final List<BoardBaseDbo> registered = boards.list();
    return new LiveView() {
      private Map<String, BoardCounts> previous;

      @Override
      public Optional<Object> read() {
        final Map<String, BoardCounts> next = snapshot(registered);
        final Map<String, BoardCounts> changed = new HashMap<>(next);
        if (previous != null) {
          changed.entrySet().removeAll(previous.entrySet());
          if (changed.isEmpty()) {
            return Optional.empty();
          }
        }
        previous = next;
        return Optional.of(changed);
      }
    };
  }

  private Map<String, BoardCounts> snapshot(List<BoardBaseDbo> registered) {
    final Map<String, BoardCounts> result = new HashMap<>();
    for (final BoardBaseDbo board : registered) {
      if (activity.paused(board.id())) {
        Optional.ofNullable(cache.get(board.id()))
            .ifPresent(c -> result.put(board.id(), c.counts()));
        continue;
      }
      try {
        final Optional<UUID> investigations = overviews.cached(board.id())
            .flatMap(BoardOverviewCache.Overview::investigationRevision);
        final Cached previous = cache.get(board.id());
        if (previous != null && previous.counts().investigations().equals(investigations)
            && controller.current(board, previous.revision())) {
          result.put(board.id(), previous.counts());
          continue;
        }
        final BoardPlacement placement = controller.placement(board);
        final BoardPlacement.Revision revision = placement.revision();
        final Cached value = cache.compute(board.id(), (key, old) ->
            old != null && old.revision().equals(revision)
                && old.counts().investigations().equals(investigations) ? old
                : new Cached(revision, BoardCounts.from(placement,
                    cards.active(placement.store()), investigations)));
        result.put(board.id(), value.counts());
      } catch (final IOException | RuntimeException failure) {
        log.warn("Cannot update board counts for {}", board.id(), failure);
        Optional.ofNullable(cache.get(board.id()))
            .ifPresent(c -> result.put(board.id(), c.counts()));
      }
    }
    return result;
  }
}
