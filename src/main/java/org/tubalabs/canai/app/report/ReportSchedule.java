package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.report.video.VideoDelivery;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "canai.engine.enabled", matchIfMissing = true)
@Slf4j
class ReportSchedule {
  private final BoardBaseService boards;
  private final ReportDelivery reports;
  private final VideoDelivery videos;
  private final RestartAdmission admission;
  private final Set<String> running = ConcurrentHashMap.newKeySet();
  private final Map<String, Instant> retry = new ConcurrentHashMap<>();

  @Scheduled(fixedDelay = 5000)
  void publish() throws IOException {
    final Optional<Permit> scan = admission.background();
    if (scan.isEmpty()) {
      return;
    }
    try (final Permit permit = scan.orElseThrow()) {
      for (final BoardBaseDbo board : boards.list()) {
        schedule(board.id(), () -> reports.deliver(board));
        schedule("youtube/" + board.id(), () -> videos.deliver(board));
      }
    }
  }

  private void schedule(String key, Delivery delivery) {
    if (retry.getOrDefault(key, Instant.MIN).isBefore(Instant.now())) {
      admission.background().ifPresent(task -> start(key, task, delivery));
    }
  }

  private void start(String key, Permit task, Delivery delivery) {
    if (!running.add(key)) {
      task.close();
      return;
    }
    try {
      Thread.startVirtualThread(() -> {
        try (task) {
          delivery.run();
          retry.remove(key);
        } catch (final IOException | RuntimeException e) {
          retry.put(key, Instant.now().plusSeconds(60));
          if (key.startsWith("youtube/")) {
            log.warn("YouTube delivery for {} will retry. Check authorization.", key);
          } else {
            log.warn("Blog publication for {} will retry", key, e);
          }
        } finally {
          running.remove(key);
        }
      });
    } catch (final RuntimeException | Error failure) {
      running.remove(key);
      task.close();
      throw failure;
    }
  }

  private interface Delivery {
    void run() throws IOException;
  }
}
