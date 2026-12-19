package org.tubalabs.canai.app.ticket.execution;

import java.util.List;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jmx.export.annotation.ManagedOperation;
import org.springframework.jmx.export.annotation.ManagedResource;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartCheckpoint;

/** Coordinates a launcher-requested restart across board workers and HTTP writes. */
@Component
@ManagedResource(objectName = "org.tubalabs.canai:type=WorkDrain")
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
@Slf4j
public class WorkDrain {
  private final Optional<BoardTicketEngine> engine;
  private final RestartAdmission admission;
  private final HarnessRunManager harnesses;
  private final List<RestartCheckpoint> checkpoints;

  @ManagedOperation(description = "Suspend workers and wait for AI operations and writes")
  public void drain() throws InterruptedException {
    admission.request();
    engine.ifPresent(BoardTicketEngine::beginDrain);
    log.info("Waiting for active ticket workers, AI operations and requests before shutdown");
    admission.awaitIdle();
    if (engine.isPresent()) {
      engine.orElseThrow().awaitIdle();
    }
    harnesses.awaitCancellations();
    checkpoints.forEach(RestartCheckpoint::save);
    log.info("Ticket workers and requests have finished");
  }
}
