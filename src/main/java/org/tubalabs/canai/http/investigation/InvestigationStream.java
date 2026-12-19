package org.tubalabs.canai.http.investigation;

import java.io.IOException;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationRoom;
import org.tubalabs.canai.app.investigation.InvestigationRoom.Signal;
import org.tubalabs.canai.integration.ai.HarnessProgress;

/** Every connection starts with the saved transcript, even after a missed terminal event. */
@Component
@RequiredArgsConstructor
final class InvestigationStream {
  private final InvestigationView view;

  private final Set<SseEmitter> clients = ConcurrentHashMap.newKeySet();
  private boolean closing;

  @EventListener(ContextClosedEvent.class)
  synchronized void shutdown() {
    closing = true;
    clients.forEach(SseEmitter::complete);
    clients.clear();
  }

  private synchronized boolean subscribe(SseEmitter emitter) {
    if (closing) {
      emitter.complete();
      return false;
    }
    clients.add(emitter);
    emitter.onCompletion(() -> clients.remove(emitter));
    emitter.onError(failure -> clients.remove(emitter));
    return true;
  }

  SseEmitter open(BoardBaseDbo board, InvestigationRoom room) throws IOException {
    room.read();
    final SseEmitter emitter = new SseEmitter(0L);
    if (!subscribe(emitter)) {
      return emitter;
    }
    Thread.startVirtualThread(() -> {
      long seen = -1;
      long snapshot = -1;
      long revision = -1;
      HarnessProgress progress = null;
      try {
        while (clients.contains(emitter)) {
          final Signal update = room.await(seen, snapshot);
          if (!clients.contains(emitter)) {
            return;
          }
          if (update.version() == seen) {
            emitter.send(SseEmitter.event().comment("keepalive"));
          } else if (update.chat().isPresent()) {
            snapshot = update.snapshot();
            emitter.send(SseEmitter.event().name("conversation")
                .data(view.snapshot(board, update.chat().get(), update.progress(),
                    update.preview())));
          } else {
            if (!update.progress().equals(progress)) {
              emitter.send(SseEmitter.event().name("progress")
                  .data(view.progress(update.progress(), update.preview())));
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
