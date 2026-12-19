package org.tubalabs.canai.app.restart;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** The last release and the next admission always observe the same cutoff. */
@Component
public final class RestartAdmission {
  private final UUID instance = UUID.randomUUID();
  private final Map<Operation, Integer> operations = new EnumMap<>(Operation.class);
  private boolean requested;
  private int workers;
  private int writes;

  public synchronized void request() {
    requested = true;
    signalIdle();
  }

  public synchronized Optional<Permit> worker() {
    if (requested) {
      return Optional.empty();
    }
    workers++;
    return Optional.of(new Permit(() -> workers--));
  }

  public synchronized Permit interactive(Operation operation) {
    if (requested && workers == 0) {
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
    writes++;
    return Optional.of(new Permit(() -> writes--));
  }

  public synchronized Status status() {
    return new Status(instance, phase(), workers, Map.copyOf(operations));
  }

  private Phase phase() {
    if (!requested) {
      return Phase.NORMAL;
    }
    if (workers > 0) {
      return Phase.TICKETS;
    }
    return operations.isEmpty() ? Phase.RESTARTING : Phase.AI;
  }

  public synchronized void awaitIdle() throws InterruptedException {
    while (phase() != Phase.RESTARTING || writes > 0) {
      wait();
    }
  }

  private void signalIdle() {
    if (phase() == Phase.RESTARTING && writes == 0) {
      notifyAll();
    }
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
          signalIdle();
        }
      }
    }
  }

  public enum Operation {
    INVESTIGATION, RETRY, SUGGESTION, REWRITE, FACT_REWRITE, PRICING, ADVICE
  }

  public enum Phase {
    NORMAL, TICKETS, AI, RESTARTING
  }

  public record Status(UUID instance, Phase phase, int workers,
                       Map<Operation, Integer> operations) {
  }
}
