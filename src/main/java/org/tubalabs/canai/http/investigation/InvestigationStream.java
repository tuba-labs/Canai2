package org.tubalabs.canai.http.investigation;

import java.io.IOException;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationRoom;
import org.tubalabs.canai.app.investigation.InvestigationRoom.Signal;

/** Every connection starts with the saved transcript, even after a missed terminal event. */
@Component
@RequiredArgsConstructor
final class InvestigationStream {
  private final InvestigationView view;

  SseEmitter open(BoardBaseDbo board, InvestigationRoom room) throws IOException {
    room.read();
    final SseEmitter emitter = new SseEmitter(0L);
    final AtomicBoolean closed = new AtomicBoolean();
    emitter.onCompletion(() -> closed.set(true));
    emitter.onError(failure -> closed.set(true));
    Thread.startVirtualThread(() -> {
      long seen = -1;
      long snapshot = -1;
      try {
        while (!closed.get()) {
          final Signal update = room.await(seen);
          if (update.version() == seen) {
            emitter.send(SseEmitter.event().comment("keepalive"));
          } else if (snapshot != update.snapshot() || update.progress().isEmpty()) {
            snapshot = update.snapshot();
            emitter.send(SseEmitter.event().name("conversation")
                .data(view.snapshot(board, room.read(), update.progress())));
          } else {
            emitter.send(SseEmitter.event().name("progress").data(update.progress()));
          }
          seen = update.version();
        }
      } catch (final NoSuchElementException removed) {
        emitter.complete();
      } catch (final InterruptedException e) {
        Thread.currentThread().interrupt();
        emitter.complete();
      } catch (final IOException | IllegalStateException disconnected) {
        emitter.completeWithError(disconnected);
      }
    });
    return emitter;
  }
}
