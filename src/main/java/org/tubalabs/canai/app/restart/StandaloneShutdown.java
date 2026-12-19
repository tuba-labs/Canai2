package org.tubalabs.canai.app.restart;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jmx.export.annotation.ManagedOperation;
import org.springframework.jmx.export.annotation.ManagedResource;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ticket.execution.WorkDrain;

/** Keep the irreversible shutdown command off managed standbys and parked instances. */
@Component
@ConditionalOnProperty(name = "canai.standby", havingValue = "false", matchIfMissing = true)
@ManagedResource(objectName = "org.tubalabs.canai:type=WorkDrain")
@RequiredArgsConstructor
public class StandaloneShutdown {
  private final WorkDrain work;

  @ManagedOperation(description = "Suspend workers and wait for AI operations and writes")
  public void drain() throws InterruptedException {
    work.drain();
  }
}
