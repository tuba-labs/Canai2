package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.health.HealthReviews;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;

/** Only the ticket scheduler can offer idle time. Keep ownership until cancellation finishes. */
@Component
@RequiredArgsConstructor
@Slf4j
public final class DreamWorker {
  private final BoardBaseService boards;
  private final RestartAdmission admission;
  private final DreamMaintenance maintenance;
  private final HealthReviews health;
  private final Map<BoardBaseDbo, Instant> retry = new HashMap<>();
  private Thread worker;
  private Instant next = Instant.MIN;

  public synchronized void idle(Instant now) {
    if (worker != null || now.isBefore(next)) {
      return;
    }
    final Optional<Permit> reservation = admission.background();
    if (reservation.isEmpty()) {
      return;
    }
    final Permit permit = reservation.orElseThrow();
    try {
      next = now.plusSeconds(60);
      worker = Thread.ofVirtual().name("dreaming").start(() -> scan(permit));
    } catch (final RuntimeException | Error failure) {
      permit.close();
      throw failure;
    }
  }

  public synchronized void yieldToTickets() {
    if (worker != null) {
      worker.interrupt();
    }
  }

  private void scan(Permit permit) {
    try (permit) {
      for (final BoardBaseDbo board : boards.list()) {
        if (Thread.currentThread().isInterrupted() || !admission.acceptingWork()) {
          return;
        }
        try {
          health.maintain(board, Clock.systemDefaultZone());
        } catch (final IOException | RuntimeException failure) {
          log.warn("Cannot schedule Code health for {}", board.id(), failure);
        }
        if (Thread.currentThread().isInterrupted() || !admission.acceptingWork()) {
          return;
        }
        if (retry.getOrDefault(board, Instant.MIN).isAfter(Instant.now())) {
          continue;
        }
        try {
          maintenance.maintain(board, Clock.systemDefaultZone());
          retry.remove(board);
        } catch (final IOException | RuntimeException e) {
          if (!Thread.currentThread().isInterrupted()) {
            retry.put(board, Instant.now().plusSeconds(900));
            maintenance.failed(board);
            log.warn("Dreaming will retry for board {} ({})", board.id(),
                e.getClass().getSimpleName());
          }
        }
      }
    } catch (final IOException e) {
      log.warn("Cannot list boards for Dreaming", e);
    } finally {
      synchronized (this) {
        worker = null;
      }
    }
  }
}
