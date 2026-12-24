package org.tubalabs.canai.http.investigation;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** One emitter per browser stream, with independently progressing subscriptions. */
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

  // Old tabs and direct consumers expect unwrapped events until they reload.
  SseEmitter open(InvestigationFeed feed, LegacyStreams.Counter counter)
      throws IOException, InterruptedException {
    feed.room().read();
    if (!counter.reserve()) {
      // EventSource will reconnect for another snapshot without pinning a socket.
      final SseEmitter snapshot = new SseEmitter();
      snapshot.send(SseEmitter.event().name("conversation")
          .data(view.snapshot(feed.board(), feed.room().await(-1, -1))));
      snapshot.complete();
      return snapshot;
    }
    final SseEmitter emitter = open(Map.of("", conversation(feed, false)), List.of());
    emitter.onCompletion(counter::release);
    return emitter;
  }

  StreamFeed conversation(InvestigationFeed feed, boolean live) {
    return (emitter, key, connected) -> feed.follow(view, emitter, key, connected, live);
  }

  synchronized SseEmitter open(Map<String, StreamFeed> feeds, List<String> missing)
      throws IOException {
    final SseEmitter emitter = new SseEmitter(0L);
    if (closing) {
      emitter.complete();
      return emitter;
    }
    for (final String key : missing) {
      InvestigationFeed.unavailable(emitter, key);
    }
    if (feeds.isEmpty()) {
      emitter.complete();
      return emitter;
    }
    clients.add(emitter);
    emitter.onCompletion(() -> clients.remove(emitter));
    emitter.onError(failure -> clients.remove(emitter));
    final AtomicInteger remaining = new AtomicInteger(feeds.size());
    feeds.forEach((key, feed) -> Thread.startVirtualThread(() -> {
      try {
        feed.follow(emitter, key, () -> clients.contains(emitter));
      } catch (final InterruptedException e) {
        Thread.currentThread().interrupt();
      } catch (final IOException | IllegalStateException disconnected) {
        if (clients.remove(emitter)) {
          emitter.completeWithError(disconnected);
        }
      } finally {
        if (remaining.decrementAndGet() == 0 && clients.remove(emitter)) {
          emitter.complete();
        }
      }
    }));
    return emitter;
  }
}
