package org.tubalabs.canai.http.investigation;

import java.io.IOException;
import java.util.NoSuchElementException;
import java.util.function.BooleanSupplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationRoom;
import org.tubalabs.canai.app.investigation.InvestigationRoom.Signal;
import org.tubalabs.canai.integration.ai.HarnessProgress;

@Slf4j
record InvestigationFeed(BoardBaseDbo board, InvestigationRoom room) {
  private record Update(String key, Object data) {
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
  void follow(InvestigationView view, SseEmitter emitter, String key, BooleanSupplier connected)
      throws IOException, InterruptedException {
    long seen = -1;
    long snapshot = -1;
    long revision = -1;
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
        send(emitter, key, "conversation", view.snapshot(board, update));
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
