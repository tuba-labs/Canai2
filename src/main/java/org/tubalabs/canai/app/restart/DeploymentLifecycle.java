package org.tubalabs.canai.app.restart;

import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.jmx.export.annotation.ManagedOperation;
import org.springframework.jmx.export.annotation.ManagedResource;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ticket.execution.WorkDrain;

/** Local launcher control. Only commit opens a new owner to external work. */
@Component
@ManagedResource(objectName = "org.tubalabs.canai:type=Deployment")
@RequiredArgsConstructor
public class DeploymentLifecycle {
  private final RuntimeOwnership ownership;
  private final RestartAdmission admission;
  private final WorkDrain work;
  private final ApplicationEventPublisher events;
  private State state = State.STARTING;

  @EventListener(ApplicationReadyEvent.class)
  synchronized void ready() {
    if (ownership.isStandby()) {
      state = State.STANDBY;
    } else {
      events.publishEvent(new OwnershipAcquired(true));
      open();
    }
  }

  @ManagedOperation
  public synchronized String status() {
    return state.name() + " " + admission.status().instance();
  }

  @ManagedOperation
  public synchronized void prepare() throws InterruptedException {
    require(State.ACTIVE);
    state = State.DRAINING;
    work.prepare();
  }

  @ManagedOperation
  public synchronized void prepareStop() throws InterruptedException {
    require(State.ACTIVE);
    state = State.DRAINING;
    work.prepareStop();
  }

  @ManagedOperation
  public synchronized void relinquish() throws InterruptedException, IOException {
    require(State.DRAINING);
    work.checkpoint();
    ownership.release();
    state = State.PARKED;
  }

  @ManagedOperation
  public synchronized void activate() throws IOException {
    require(State.STANDBY);
    acquire();
    admission.switching();
    state = State.ACTIVATED;
  }

  @ManagedOperation
  public synchronized void commit() {
    require(State.ACTIVATED);
    open();
  }

  @ManagedOperation
  public synchronized void resume() throws IOException {
    if (state == State.PARKED) {
      acquire();
    } else {
      require(State.DRAINING);
    }
    open();
  }

  private void open() {
    admission.open();
    state = State.ACTIVE;
    events.publishEvent(new AdmissionOpened());
  }

  @ManagedOperation
  public synchronized void retire() throws IOException {
    if (state == State.ACTIVATED) {
      ownership.release();
    } else if (state != State.STANDBY) {
      require(State.PARKED);
    }
    admission.retire();
    state = State.RETIRED;
  }

  private void acquire() throws IOException {
    ownership.acquire();
    try {
      events.publishEvent(new OwnershipAcquired(false));
    } catch (final RuntimeException failure) {
      ownership.release();
      throw failure;
    }
  }

  private void require(State expected) {
    if (state != expected) {
      throw new IllegalStateException("Expected " + expected + " but was " + state);
    }
  }

  private enum State {
    STARTING, STANDBY, ACTIVE, DRAINING, PARKED, ACTIVATED, RETIRED
  }
}
