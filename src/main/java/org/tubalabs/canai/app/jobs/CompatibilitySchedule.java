package org.tubalabs.canai.app.jobs;

import java.io.IOException;
import java.util.Optional;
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
@ConditionalOnProperty(name = "canai.engine.enabled", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
final class CompatibilitySchedule {
  private final BoardBaseService boards;
  private final BoardJobs jobs;
  private final RestartAdmission admission;

  @Scheduled(fixedDelay = 1000, scheduler = "displayScheduler")
  void dispatch() {
    final Optional<Permit> permit = admission.reconciliation();
    if (permit.isEmpty()) {
      return;
    }
    try (final Permit ignored = permit.get()) {
      for (final BoardBaseDbo board : boards.list()) {
        try {
          jobs.start(board, BoardJob.COMPATIBILITY, false);
        } catch (final IOException | RuntimeException e) {
          log.warn("Cannot schedule instruction review for {}", board.id(), e);
        }
      }
    } catch (final IOException e) {
      log.warn("Cannot list boards for instruction review", e);
    }
  }
}
