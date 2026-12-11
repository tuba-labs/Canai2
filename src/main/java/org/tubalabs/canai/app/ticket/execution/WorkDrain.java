package org.tubalabs.canai.app.ticket.execution;

import java.util.Optional;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jmx.export.annotation.ManagedOperation;
import org.springframework.jmx.export.annotation.ManagedResource;
import org.springframework.stereotype.Component;

/** Coordinates a launcher-requested restart across board workers and HTTP writes. */
@Component
@ManagedResource(objectName = "org.tubalabs.canai:type=WorkDrain")
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
@Slf4j
public class WorkDrain {
  private final Optional<BoardTicketEngine> engine;
  private final TicketHarnessRunner harnesses;
  private boolean draining;
  private int writes;

  public synchronized boolean beginWrite() {
    if (draining) {
      return false;
    }
    writes++;
    return true;
  }

  public synchronized void endWrite() {
    if (--writes == 0) {
      notifyAll();
    }
  }

  @ManagedOperation(description = "Close admission and wait for ticket workers and writes to finish")
  public void drain() throws InterruptedException {
    synchronized (this) {
      draining = true;
      engine.ifPresent(BoardTicketEngine::beginDrain);
      log.info("Waiting for active ticket workers and requests before shutdown");
      while (writes != 0) {
        wait();
      }
    }
    if (engine.isPresent()) {
      engine.orElseThrow().awaitIdle();
    }
    harnesses.awaitCancellations();
    log.info("Ticket workers and requests have finished");
  }
}
