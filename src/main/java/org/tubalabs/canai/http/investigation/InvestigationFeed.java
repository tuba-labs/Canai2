package org.tubalabs.canai.http.investigation;

import java.io.IOException;
import java.util.NoSuchElementException;
import java.util.function.BooleanSupplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationRoom;
import org.tubalabs.canai.app.investigation.InvestigationRoom.Signal;
import org.tubalabs.canai.http.investigation.InvestigationView.Snapshot;
import org.tubalabs.canai.integration.ai.HarnessProgress;

@Slf4j
record InvestigationFeed(BoardBaseDbo board, InvestigationRoom room) {
  private record Update(String key, Object data) {
  }

  /** A retry or review can also change an earlier turn. Replace from the first difference. */
  private record Transcript(String base, int prefix, Snapshot tail) {
    static Transcript between(Snapshot previous, Snapshot current) {
      int prefix = 0;
      final int limit = Math.min(previous.history().size(), current.history().size());
      while (prefix < limit
          && previous.history().get(prefix).equals(current.history().get(prefix))) {
        prefix++;
      }
      return new Transcript(previous.revision(), prefix, current.toBuilder()
          .history(current.history().subList(prefix, current.history().size())).build());
    }
  }

  static void unavailable(SseEmitter emitter, String key) throws IOException {
    if (!key.isEmpty()) {
      emitter.send(SseEmitter.event().name("unavailable").data(new Update(key, null)));
    }
  }

  private static void send(SseEmitter emitter, String key, String type, Object data)
      throws IOException {
    emitter.send(SseEmitter.event().name(type).data(key.isEmpty() ? data : new Update(key, data)));
  }

  /** Reconnect from a full transcript. Later events only carry what changed. */
  void follow(InvestigationView view, SseEmitter emitter, String key, BooleanSupplier connected,
      boolean live)
      throws IOException, InterruptedException {
    long seen = -1;
    long snapshot = -1;
    long revision = -1;
    Snapshot previous = null;
    HarnessProgress progress = null;
    while (connected.getAsBoolean()) {
      final Signal update;
      try {
        update = room.await(seen, snapshot);
      } catch (final NoSuchElementException removed) {
        unavailable(emitter, key);
        return;
      } catch (final IOException e) {
        log.warn("Could not read investigation on board {}", board.id(), e);
        unavailable(emitter, key);
        return;
      }
      if (!connected.getAsBoolean()) {
        return;
      }
      if (update.version() == seen) {
        emitter.send(SseEmitter.event().comment("keepalive"));
      } else if (update.chat().isPresent()) {
        snapshot = update.snapshot();
        final Snapshot current = view.snapshot(board, update);
        if (live && previous != null) {
          send(emitter, key, "transcript", Transcript.between(previous, current));
        } else {
          send(emitter, key, live ? "init" : "conversation", current);
        }
        previous = current;
      }
      // Preserve incremental events for existing consumers even when history also changed.
      if (update.version() != seen && (update.chat().isEmpty()
          || seen != -1 && update.preview().attempt().isPresent())) {
        if (!update.progress().equals(progress)) {
          send(emitter, key, "progress", view.progress(update.progress(), update.preview()));
        }
        if (revision != update.preview().revision()) {
          send(emitter, key, "preview", view.preview(update.preview()));
          // Sample the newest complete prefix after each send, even for slow clients.
          Thread.sleep(75);
        }
      }
      revision = update.preview().revision();
      progress = update.progress();
      seen = update.version();
    }
  }
}
