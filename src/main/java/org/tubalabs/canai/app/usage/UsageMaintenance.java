package org.tubalabs.canai.app.usage;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;

@Component
@RequiredArgsConstructor
@Slf4j
final class UsageMaintenance {
  private final RestartAdmission admission;
  private final BoardBaseService boards;
  private final UsageHistory history;
  private volatile LocalDate complete;
  private boolean running;

  @EventListener(OwnershipAcquired.class)
  synchronized void reset() {
    complete = null;
  }

  @Scheduled(fixedDelay = 60000)
  synchronized void schedule() {
    final LocalDate today = LocalDate.now(ZoneOffset.UTC);
    if (running || today.equals(complete)) {
      return;
    }
    final Optional<Permit> permit = admission.reconciliation();
    if (permit.isPresent()) {
      running = true;
      Thread.startVirtualThread(() -> {
        try (final Permit ignored = permit.orElseThrow()) {
          catchUp(today);
        } finally {
          finished();
        }
      });
    }
  }

  void catchUp(LocalDate today) {
    try {
      boolean retry = false;
      for (final BoardBaseDbo board : boards.list()) {
        try {
          history.board(board.id()).maintain();
        } catch (final IOException | RuntimeException unavailable) {
          retry = true;
          log.warn("Board usage summaries unavailable.");
        }
      }
      if (!retry) {
        complete = today;
      }
    } catch (final IOException | RuntimeException unavailable) {
      log.warn("Retrying nightly usage summaries.");
    }
  }

  private synchronized void finished() {
    running = false;
  }
}
