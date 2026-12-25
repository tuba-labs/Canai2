package org.tubalabs.canai.http.investigation;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationRoom.Signal;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.http.DisplaySession;
import org.tubalabs.canai.http.LiveViews;

@RestController
@RequiredArgsConstructor
@Slf4j
class InvestigationEventsController {
  private final StartupChecks startup;
  private final InvestigationAccess investigations;
  private final InvestigationStream stream;
  private final InvestigationView view;
  private final RestartAdmission admission;
  private final LiveViews views;
  private final DisplaySession display;
  private final BoardTicketManager tickets;

  /** A short read for browsers that cannot share a worker. */
  @GetMapping("/r/{id}/investigations/{key}/snapshot")
  ResponseEntity<InvestigationView.Snapshot> snapshot(@PathVariable String id,
      @PathVariable UUID key) throws IOException, InterruptedException {
    if (!startup.ready()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }
    try {
      final BoardBaseDbo board = display.board(id);
      final Signal update = investigations.room(board, key).await(-1, -1);
      return ResponseEntity.ok().cacheControl(CacheControl.noStore())
          .body(view.snapshot(board, update));
    } catch (final NoSuchElementException missing) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown investigation", missing);
    }
  }

  @GetMapping(value = "/investigation-events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  SseEmitter events(@RequestParam List<String> watch, HttpServletRequest request)
      throws IOException {
    if (!startup.ready()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }
    if (watch.isEmpty() || watch.size() > 64) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
    // A surviving worker may reconnect after a session change. Never send it the new view.
    final String scope = request.getParameter("scope");
    if (scope != null && !scope.equals(display.partition())) {
      return stream.open(Map.of(), watch);
    }
    final boolean live = "1".equals(request.getParameter("live"));
    final Map<String, StreamFeed> feeds = new LinkedHashMap<>();
    final List<String> missing = new ArrayList<>();
    for (final String key : new LinkedHashSet<>(watch)) {
      final int split = key.indexOf('/');
      if (live && split < 0 && key.indexOf(':') > 0 && !key.endsWith(":")) {
        try {
          // The optional port number routes replies only. Resolve access from the request.
          final String topic = key.replaceFirst("^[0-9]+!", "");
          feeds.put(key, stream.display(topic, new DisplayFeed(tickets.changes(), admission,
              views.subscribe(topic, request.getContextPath()))));
        } catch (final IOException | IllegalArgumentException | NoSuchElementException e) {
          missing.add(key);
        }
        continue;
      }
      if (split < 1) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
      }
      try {
        final UUID chat = UUID.fromString(key.substring(split + 1));
        final BoardBaseDbo board = display.board(key.substring(0, split));
        if (investigations.exists(board, chat)) {
          feeds.put(key, stream.conversation(investigations.feed(board, chat), live));
        } else {
          missing.add(key);
        }
      } catch (final IllegalArgumentException e) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid investigation", e);
      } catch (final NoSuchElementException e) {
        missing.add(key);
      } catch (final IOException e) {
        log.warn("Cannot subscribe to investigation {}", key, e);
        missing.add(key);
      }
    }
    return stream.open(feeds, missing);
  }
}
