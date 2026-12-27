package org.tubalabs.canai.app.restart;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.annotation.PostConstruct;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;

/** The last release and the next admission always observe the same cutoff. */
@Component
public final class RestartAdmission {
  private final UUID instance = UUID.randomUUID();
  private final Map<Permit, PendingOperation> operations = new HashMap<>();
  private final Set<Permit> writes = new HashSet<>();
  private final Map<Permit, Thread> interruptible = new HashMap<>();
  private Gate gate = Gate.OPEN;
  private WorkSettingsDbo work = WorkSettingsDbo.DEFAULT;
  private boolean detach;
  private boolean upgrade;
  private boolean prepared;
  private int workers;
  private int background;
  private int reconciliations;
  private Set<Permit> pending = Set.of();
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
    beginPreparation(handover);
    awaitPrepared();
  }

  public synchronized boolean detaching() {
    return detach && gate == Gate.PREPARING;
  }

  /** Keep the current MCP endpoint live through preparation, rebuilds and outstanding writes. */
  public synchronized boolean detachingCalls() {
    return detach && gate == Gate.HANDOVER && localWorkFinished()
        && writes.isEmpty() && reconciliations == 0;
  }

  public void beginPreparation() {
    beginPreparation(true);
  }

  private synchronized void beginPreparation(boolean handover) {
    if (gate != Gate.OPEN) {
      throw new IllegalStateException("Only an active instance can prepare for handover.");
    }
    detach = handover;
    prepared = false;
    gate = Gate.PREPARING;
    pending = Set.copyOf(writes);
    interruptible.forEach(Permit::interrupt);
  }

  public synchronized void awaitPrepared() throws InterruptedException {
    while (!localWorkFinished() || pending.stream().anyMatch(writes::contains)) {
      wait();
    }
    pending = Set.of();
    prepared = detach;
  }

  private boolean localWorkFinished() {
    return workers == 0 && background == 0 && !hasLocalOperations();
  }

  private boolean hasLocalOperations() {
    return !detach ? !operations.isEmpty()
        : operations.keySet().stream().anyMatch(permit -> !permit.transferable);
  }

  public synchronized void request() {
    if (gate == Gate.PREPARING) {
      gate = Gate.HANDOVER;
    } else if (gate == Gate.OPEN) {
      gate = Gate.REQUESTED;
      interruptible.forEach(Permit::interrupt);
    }
    notifyAll();
  }

  synchronized void open() {
    pending = Set.of();
    detach = false;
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

  /** Close worker admission before returning from the request, without changing saved pauses. */
  public synchronized Optional<Permit> reserveUpgrade() {
    if (gate != Gate.OPEN || upgrade) {
      return Optional.empty();
    }
    upgrade = true;
    return Optional.of(new Permit(() -> upgrade = false));
  }

  public synchronized Optional<Permit> background() {
    if (gate != Gate.OPEN || upgrade) {
      return Optional.empty();
    }
    background++;
    return Optional.of(new Permit(() -> background--));
  }

  /** Interrupt disposable work at the cutoff, but still wait for its cleanup. */
  public synchronized Permit interruptibleBackground() {
    final Permit permit = background().orElseThrow(RestartPendingException::new);
    interruptible.put(permit, Thread.currentThread());
    return permit;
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
    return gate == Gate.OPEN && !upgrade && !work.paused();
  }

  public synchronized Optional<Permit> worker() {
    if (!acceptingWork()) {
      return Optional.empty();
    }
    workers++;
    return Optional.of(new Permit(() -> workers--));
  }

  public synchronized Optional<Permit> recovery() {
    if (gate != Gate.OPEN || upgrade) {
      return Optional.empty();
    }
    workers++;
    return Optional.of(new Permit(() -> workers--));
  }

  public Permit interactive(Operation operation) {
    return interactive(new PendingOperation(operation, "", ""));
  }

  public Permit interactive(Operation operation, BoardBaseDbo board) {
    return interactive(new PendingOperation(operation, board.id(), board.name()));
  }

  private synchronized Permit interactive(PendingOperation operation) {
    if (aiPaused(phase())) {
      throw new RestartPendingException();
    }
    final Permit permit = new Permit(() -> { });
    operations.put(permit, operation);
    return permit;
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
    final Map<PendingOperation, Integer> counts = new HashMap<>();
    operations.values().forEach(operation -> counts.merge(operation, 1, Integer::sum));
    return new Status(instance, phase, workers, Map.copyOf(counts),
        acceptingWork(), aiPaused(phase), work.paused(), work.paused() ? work.reason() : "",
        !work.paused() || work.enableOnStart(), detaching(), upgrade);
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
    if (gate == Gate.OPEN || gate == Gate.PREPARING && workers == 0 && !hasLocalOperations()) {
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
    private volatile boolean interrupted;
    private boolean transferable;

    private Permit(Runnable release) {
      this.release = release;
    }

    private void interrupt(Thread thread) {
      interrupted = true;
      thread.interrupt();
    }

    public boolean interruptedByRestart() {
      return interrupted;
    }

    /** The agent has accepted this turn and can return it to the next application owner. */
    public void allowHandover() {
      synchronized (RestartAdmission.this) {
        transferable = true;
        RestartAdmission.this.notifyAll();
      }
    }

    @Override
    public void close() {
      synchronized (RestartAdmission.this) {
        if (release != null) {
          release.run();
          release = null;
          operations.remove(this);
          writes.remove(this);
          interruptible.remove(this);
          RestartAdmission.this.notifyAll();
        }
      }
    }
  }

  public enum Operation {
    INVESTIGATION, RETRY, SUGGESTION, REWRITE, FACT_REWRITE, PRICING, ADVICE, CATEGORY_DISCOVERY,
    INSTRUCTION_DRAFT, DREAM_UPDATE, KNOWLEDGE_AUDIT, SUMMARY_REWRITE
  }

  public enum Phase {
    NORMAL, TICKETS, AI, RESTARTING
  }

  public record PendingOperation(Operation operation, String boardId, String boardName) {
  }

  public record Status(UUID instance, Phase phase, int workers,
                       @JsonIgnore Map<PendingOperation, Integer> pendingOperations,
                       boolean acceptingWork,
                       boolean aiPaused, boolean paused, String reason, boolean resumesOnStart,
                       boolean handover, boolean upgrading) {
    @JsonProperty("operations")
    public Map<Operation, Integer> operations() {
      final Map<Operation, Integer> totals = new EnumMap<>(Operation.class);
      pendingOperations.forEach((key, count) -> totals.merge(key.operation(), count, Integer::sum));
      return Map.copyOf(totals);
    }
  }
}
