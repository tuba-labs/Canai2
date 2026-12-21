package org.tubalabs.canai.app.ticket.execution;

import java.util.List;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartCheckpoint;

/** Coordinates a launcher-requested restart across board workers and HTTP writes. */
@Component
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
@Slf4j
public class WorkDrain {
  private final Optional<BoardTicketEngine> engine;
  private final RestartAdmission admission;
  private final HarnessRunManager harnesses;
  private final List<RestartCheckpoint> checkpoints;

  public void prepare() throws InterruptedException {
    if (engine.isPresent()) {
      engine.orElseThrow().prepare();
    } else {
      admission.prepare();
    }
    harnesses.awaitCancellations();
  }

  public void prepareStop() throws InterruptedException {
    admission.prepare(false);
    harnesses.awaitCancellations();
  }

  /** Managed handover keeps the executor alive until the public route is verified. */
  public void checkpoint() throws InterruptedException {
    admission.request();
    admission.awaitIdle();
    harnesses.awaitCancellations();
    admission.seal();
    checkpoints.forEach(RestartCheckpoint::save);
  }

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
