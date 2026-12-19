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
      long revision = -1;
      String progress = "";
      try {
        while (!closed.get()) {
          final Signal update = room.await(seen, snapshot);
          if (update.version() == seen) {
            emitter.send(SseEmitter.event().comment("keepalive"));
          } else if (update.chat().isPresent()) {
            snapshot = update.snapshot();
            emitter.send(SseEmitter.event().name("conversation")
                .data(view.snapshot(board, update.chat().get(), update.progress(),
                    update.preview())));
          } else {
            if (!progress.equals(update.progress())) {
              emitter.send(SseEmitter.event().name("progress").data(update.progress()));
            }
            if (revision != update.preview().revision()) {
              emitter.send(SseEmitter.event().name("preview").data(view.preview(update.preview())));
              // Sample the newest complete prefix after each send, even for slow clients.
              Thread.sleep(75);
            }
          }
          revision = update.preview().revision();
          progress = update.progress();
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
