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
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "canai.engine.enabled", matchIfMissing = true)
@Slf4j
class ReportSchedule {
  private final BoardBaseService boards;
  private final ReportDelivery reports;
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
        if (retry.getOrDefault(board.id(), Instant.MIN).isBefore(Instant.now())) {
          admission.background().ifPresent(task -> start(board, task));
        }
      }
    }
  }

  private void start(BoardBaseDbo board, Permit task) {
    if (!running.add(board.id())) {
      task.close();
      return;
    }
    try {
      Thread.startVirtualThread(() -> {
        try (task) {
          reports.deliver(board);
          retry.remove(board.id());
        } catch (final IOException | RuntimeException e) {
          retry.put(board.id(), Instant.now().plusSeconds(60));
          log.warn("Blog publication for {} will retry", board.id(), e);
        } finally {
          running.remove(board.id());
        }
      });
    } catch (final RuntimeException | Error failure) {
      running.remove(board.id());
      task.close();
      throw failure;
    }
  }
}
