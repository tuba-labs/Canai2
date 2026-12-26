package org.tubalabs.canai.http;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;

@RestController
@RequiredArgsConstructor
@Slf4j
class NavigationCounts {
  private final DisplaySession display;
  private final BoardActivity activity;
  private final BoardController controller;
  private final BoardCardCache cards;
  private final BoardOverviewCache overviews;

  record Cached(BoardPlacement.Revision revision, BoardCounts counts) {
  }

  @GetMapping("/board-counts")
  ResponseEntity<Map<String, BoardCounts>> counts() throws IOException {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(snapshot(display.navigation(), display.polls()));
  }

  LiveView subscribe(List<BoardBaseDbo> visible) {
    final List<BoardBaseDbo> registered = List.copyOf(visible);
    final LiveView.Reader reader = new LiveView.Reader() {
      private final Map<String, Cached> cache = new HashMap<>();
      private Map<String, BoardCounts> previous;

      @Override
      public Optional<Object> read() {
        final Map<String, BoardCounts> next = snapshot(registered, cache);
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
    return new LiveView(registered.stream().map(BoardBaseDbo::id).collect(Collectors.toSet()),
        reader);
  }

  private Map<String, BoardCounts> snapshot(List<BoardBaseDbo> registered,
      Map<String, Cached> cache) {
    final Map<String, BoardCounts> result = new HashMap<>();
    for (final BoardBaseDbo board : registered) {
      if (activity.paused(board.id())) {
        Optional.ofNullable(cache.get(board.id()))
            .ifPresent(c -> result.put(board.id(), c.counts()));
        continue;
      }
      try {
        final Optional<BoardOverviewCache.Overview> overview = overviews.cached(board.id());
        final Optional<UUID> investigations = overview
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
                    cards.active(placement.store()), investigations,
                    overview.flatMap(BoardOverviewCache.Overview::chats).orElse(List.of()))));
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
