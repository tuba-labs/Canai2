package org.tubalabs.canai.http.investigation;

import java.io.IOException;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.tubalabs.canai.app.board.data.DisplayChanges;
import org.tubalabs.canai.app.board.data.DisplayChanges.Subscription;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.http.LiveView;

@Slf4j
record DisplayFeed(DisplayChanges changes, RestartAdmission admission, LiveView view)
    implements StreamFeed {
  private record Update(String key, long revision, Object data) {
  }

  @Override
  public void follow(SseEmitter emitter, String key, BooleanSupplier connected)
      throws IOException, InterruptedException {
    display(emitter, key, connected, () -> false);
  }

  void display(SseEmitter emitter, String key, BooleanSupplier connected, BooleanSupplier paused)
      throws IOException, InterruptedException {
    try (final Subscription subscription = changes.subscribe(view.boards())) {
      stream(emitter, key, connected, subscription, paused);
    }
  }

  private void stream(SseEmitter emitter, String key, BooleanSupplier connected,
      Subscription subscription, BooleanSupplier paused) throws IOException, InterruptedException {
    long revision = 0;
    int idle = 0;
    while (connected.getAsBoolean()) {
      subscription.beginRead();
      final Optional<Object> update;
      try (final Permit ignored = admission.read().orElseThrow()) {
        if (paused.getAsBoolean()) {
          emitter.send(SseEmitter.event().name("paused").data(new Update(key, revision, null)));
          return;
        }
        update = view.read();
      } catch (final IOException | RuntimeException failure) {
        log.warn("Live view unavailable for {}", key, failure);
        InvestigationFeed.unavailable(emitter, key);
        return;
      }
      if (!connected.getAsBoolean()) {
        return;
      }
      if (update.isPresent()) {
        final String type = revision == 0 ? "init" : "update";
        emitter.send(SseEmitter.event().name(type)
            .data(new Update(key, ++revision, update.orElseThrow())));
        idle = 0;
      } else if (++idle >= 10) {
        emitter.send(SseEmitter.event().name("heartbeat").data(key));
        idle = 0;
      }
      if (!connected.getAsBoolean()) {
        return;
      }
      // Worker activity and overview inputs also change independently of ticket writes.
      subscription.await(1000);
      Thread.sleep(75);
    }
  }
}
