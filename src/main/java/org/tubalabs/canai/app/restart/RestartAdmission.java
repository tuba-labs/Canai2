package org.tubalabs.canai.app.restart;

import jakarta.annotation.PostConstruct;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/** The last release and the next admission always observe the same cutoff. */
@Component
public final class RestartAdmission {
  private final UUID instance = UUID.randomUUID();
  private final Map<Operation, Integer> operations = new EnumMap<>(Operation.class);
  private final Set<Permit> writes = new HashSet<>();
  private Gate gate = Gate.OPEN;
  private WorkSettingsDbo work = WorkSettingsDbo.DEFAULT;
  private boolean detach;
  private boolean prepared;
  private int workers;
  private int background;
  private int reconciliations;
  private Set<Permit> pending = Set.of();
  private boolean drainingQueue;
  private int readers;

  @PostConstruct
  synchronized void starting() {
    // Even standalone scheduling can start before Spring publishes application readiness.
    gate = Gate.SEALED;
  }

  /** Wait for work already underway without making later form submissions wait for Git. */
  public void prepare() throws InterruptedException {
    prepare(true);
  }

  public void prepare(boolean handover) throws InterruptedException {
    beginPreparation();
    awaitPrepared(handover);
  }

  public synchronized boolean detaching() {
    return detach && gate == Gate.PREPARING;
  }

  public synchronized Instant beginPreparation() {
    if (gate != Gate.OPEN) {
      throw new IllegalStateException("Only an active instance can prepare for handover.");
    }
    detach = false;
    prepared = false;
    gate = Gate.PREPARING;
    pending = Set.copyOf(writes);
    return Instant.now();
  }

  public synchronized void drainQueue() {
    drainingQueue = gate == Gate.PREPARING && !work.paused();
  }

  public void awaitPrepared() throws InterruptedException {
    awaitPrepared(true);
  }

  private synchronized void awaitPrepared(boolean handover) throws InterruptedException {
    detach = handover;
    drainingQueue = false;
    while (workers > 0 || background > 0 || !operations.isEmpty()
        || pending.stream().anyMatch(writes::contains)) {
      wait();
    }
    pending = Set.of();
    prepared = handover;
  }

  public synchronized void request() {
    if (gate == Gate.PREPARING) {
      gate = Gate.HANDOVER;
    } else if (gate == Gate.OPEN) {
      gate = Gate.REQUESTED;
    }
    notifyAll();
  }

  synchronized void open() {
    pending = Set.of();
    drainingQueue = false;
    gate = Gate.OPEN;
    notifyAll();
  }

  synchronized void retire() {
    gate = Gate.RETIRED;
    notifyAll();
  }

  synchronized void switching() {
    gate = Gate.SWITCHING;
  }

  public synchronized boolean awaitRoute() throws InterruptedException {
    final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (gate == Gate.SWITCHING && System.nanoTime() < deadline) {
      wait(100);
    }
    return gate == Gate.RETIRED;
  }

  public synchronized Optional<Permit> background() {
    if (gate != Gate.OPEN) {
      return Optional.empty();
    }
    background++;
    return Optional.of(new Permit(() -> background--));
  }

  /** Ticket scans and durable outboxes stay active until the final request drains them. */
  public synchronized Optional<Permit> reconciliation() {
    if (gate != Gate.OPEN && gate != Gate.PREPARING) {
      return Optional.empty();
    }
    reconciliations++;
    return Optional.of(new Permit(() -> reconciliations--));
  }

  public synchronized Optional<Permit> read() {
    if (gate == Gate.SEALED || gate == Gate.SWITCHING || gate == Gate.RETIRED) {
      return Optional.empty();
    }
    readers++;
    return Optional.of(new Permit(() -> readers--));
  }

  synchronized void configure(WorkSettingsDbo settings) {
    work = settings;
  }

  public synchronized WorkSettingsDbo workSettings() {
    return work;
  }

  public synchronized boolean acceptingWork() {
    return gate == Gate.OPEN && !work.paused();
  }

  public synchronized Optional<Permit> worker() {
    return reserveWorker(acceptingWork());
  }

  public synchronized Optional<Permit> queuedWorker() {
    return reserveWorker(gate == Gate.PREPARING && drainingQueue && !work.paused());
  }

  private Optional<Permit> reserveWorker(boolean allowed) {
    if (!allowed) {
      return Optional.empty();
    }
    workers++;
    return Optional.of(new Permit(() -> workers--));
  }

  public synchronized Optional<Permit> recovery() {
    if (gate != Gate.OPEN) {
      return Optional.empty();
    }
    workers++;
    return Optional.of(new Permit(() -> workers--));
  }

  public synchronized Permit interactive(Operation operation) {
    if (aiPaused(phase())) {
      throw new RestartPendingException();
    }
    operations.merge(operation, 1, Integer::sum);
    return new Permit(() -> operations.compute(operation,
        (key, count) -> count == 1 ? null : count - 1));
  }

  public synchronized Optional<Permit> write() {
    if (phase() == Phase.RESTARTING) {
      return Optional.empty();
    }
    final Permit permit = new Permit(() -> { });
    writes.add(permit);
    return Optional.of(permit);
  }

  public synchronized Status status() {
    final Phase phase = phase();
    return new Status(instance, phase, workers, Map.copyOf(operations),
        acceptingWork(), aiPaused(phase), work.paused(), work.paused() ? work.reason() : "",
        !work.paused() || work.enableOnStart(), drainingQueue && !work.paused());
  }

  // Close admission after ticket work ends, then let already accepted requests finish.
  private boolean aiPaused(Phase phase) {
    return switch (phase) {
      case TICKETS -> false;
      case AI, RESTARTING -> true;
      case NORMAL -> gate == Gate.PREPARING && !prepared;
    };
  }

  private Phase phase() {
    if (gate == Gate.HANDOVER) {
      return Phase.RESTARTING;
    }
    if (gate == Gate.PREPARING && drainingQueue && !work.paused()) {
      return Phase.TICKETS;
    }
    if (gate == Gate.OPEN || gate == Gate.PREPARING && workers == 0 && operations.isEmpty()) {
      return Phase.NORMAL;
    }
    if (workers > 0) {
      return Phase.TICKETS;
    }
    return operations.isEmpty() ? Phase.RESTARTING : Phase.AI;
  }

  public synchronized void awaitIdle() throws InterruptedException {
    while (phase() != Phase.RESTARTING || workers > 0 || !operations.isEmpty()
        || !writes.isEmpty() || background > 0 || reconciliations > 0) {
      wait();
    }
  }

  /** GET handlers may import boards or consume draft cookies. Fence them too. */
  public synchronized void seal() throws InterruptedException {
    awaitIdle();
    switching();
    while (readers > 0) {
      wait();
    }
  }

  private enum Gate {
    SEALED, OPEN, PREPARING, REQUESTED, HANDOVER, SWITCHING, RETIRED
  }

  public final class Permit implements AutoCloseable {
    private Runnable release;

    private Permit(Runnable release) {
      this.release = release;
    }

    @Override
    public void close() {
      synchronized (RestartAdmission.this) {
        if (release != null) {
          release.run();
          release = null;
          writes.remove(this);
          RestartAdmission.this.notifyAll();
        }
      }
    }
  }

  public enum Operation {
    INVESTIGATION, RETRY, SUGGESTION, REWRITE, FACT_REWRITE, PRICING, ADVICE, CATEGORY_DISCOVERY,
    INSTRUCTION_DRAFT, DREAM_UPDATE
  }

  public enum Phase {
    NORMAL, TICKETS, AI, RESTARTING
  }

  public record Status(UUID instance, Phase phase, int workers,
                       Map<Operation, Integer> operations, boolean acceptingWork,
                       boolean aiPaused, boolean paused, String reason, boolean resumesOnStart,
                       boolean drainingQueue) {
  }
}
