package org.tubalabs.canai.app.ai;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.agent.AgentClient;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.agent.AgentResources.Build;
import org.tubalabs.canai.app.agent.AgentResources.Positions;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ResourceLimitChanged;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.McpConnection.ResourceWait;

/** One FIFO across all boards. The manager monitor guards the queue and every run's state. */
@Component
public final class ResourceLeaseManager {
  private final BoardSettingsManager settings;
  private final Clock clock;
  private final Optional<AgentClient> service;
  private final Map<Run, Pending> queue = new LinkedHashMap<>();
  private int limit;
  private int holders;

  public ResourceLeaseManager(BoardSettingsManager settings) {
    this(settings, Clock.systemUTC());
  }

  ResourceLeaseManager(BoardSettingsManager settings, Clock clock) {
    this.settings = settings;
    this.clock = clock;
    service = Optional.empty();
  }

  @Autowired
  ResourceLeaseManager(BoardSettingsManager settings, Optional<AgentClient> service) {
    this.settings = settings;
    clock = Clock.systemUTC();
    this.service = service;
  }

  public static ResourceLeaseManager service() {
    final ResourceLeaseManager leases = new ResourceLeaseManager(null, Clock.systemUTC());
    leases.limit = 1;
    return leases;
  }

  public synchronized Run open(String board, UUID exchange, Duration timeout, Instant expires) {
    if (limit == 0) {
      try {
        limit = settings.loadScheduling().maxResourceLeases().orElseThrow();
      } catch (final IOException | IllegalArgumentException e) {
        throw new AgentException("Cannot read scheduling settings.", e);
      }
    }
    final Duration reserve = timeout.compareTo(Duration.ofMinutes(5)) < 0
        ? timeout.dividedBy(10) : Duration.ofSeconds(30);
    final Instant deadline = clock.instant().plus(timeout).minus(reserve);
    return new Run(board, exchange, deadline.isBefore(expires) ? deadline : expires, expires,
        timeout);
  }

  @EventListener
  public synchronized void resize(ResourceLimitChanged change) {
    service.ifPresent(client -> client.resources("resize", Integer.toString(change.limit())));
    limit = change.limit();
    drain();
  }

  public record Occupancy(int occupied, Optional<Integer> capacity, int waiting) {
  }

  /** Observe the queue without granting leases, expiring requests or initializing the limit. */
  public Occupancy occupancy() {
    if (service.isPresent()) {
      try {
        return AgentJson.decode(service.get().resources("occupancy", ""), Occupancy.class);
      } catch (final RuntimeException unavailable) {
        return new Occupancy(0, Optional.empty(), 0);
      }
    }
    synchronized (this) {
      if (limit != 0) {
        final Instant now = clock.instant();
        final int waiting = (int) queue.keySet().stream()
            .filter(run -> now.isBefore(run.deadline)).count();
        return new Occupancy(holders, Optional.of(limit), waiting);
      }
    }
    // No run has opened yet. Keep settings I/O outside the scheduling monitor.
    try {
      return new Occupancy(0, settings.loadScheduling().maxResourceLeases(), 0);
    } catch (final IOException | RuntimeException ignored) {
      return new Occupancy(0, Optional.empty(), 0);
    }
  }

  public synchronized Map<UUID, Integer> positions(String board) {
    return positions(board, true);
  }

  public synchronized Map<UUID, Integer> observePositions(String board) {
    return positions(board, false);
  }

  private Map<UUID, Integer> positions(String board, boolean schedule) {
    if (service.isPresent()) {
      try {
        final String operation = schedule ? "positions" : "observePositions";
        return AgentJson.decode(service.get().resources(operation, board), Positions.class)
            .values();
      } catch (final RuntimeException unavailable) {
        return Map.of();
      }
    }
    if (schedule) {
      drain();
    }
    final Instant now = clock.instant();
    final Map<UUID, Integer> positions = new HashMap<>();
    int position = 0;
    for (final Run run : queue.keySet()) {
      if (!now.isBefore(run.deadline)) {
        continue;
      }
      position++;
      if (run.board.equals(board)) {
        positions.put(run.exchange, position);
      }
    }
    return Map.copyOf(positions);
  }

  private void drain() {
    final Iterator<Map.Entry<Run, Pending>> entries = queue.entrySet().iterator();
    while (entries.hasNext()) {
      final Map.Entry<Run, Pending> entry = entries.next();
      final Run run = entry.getKey();
      if (clock.instant().isBefore(run.deadline)) {
        if (holders >= limit) {
          continue;
        }
        run.lease = entry.getValue().id();
        holders++;
      }
      entries.remove();
      run.finishWait();
      entry.getValue().ready().countDown();
    }
  }

  private record Pending(UUID id, CountDownLatch ready) {
    Pending() {
      this(UUID.randomUUID(), new CountDownLatch(1));
    }
  }

  /** The object identity is the capability. Exchange IDs only correlate live progress. */
  @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
  public final class Run implements AutoCloseable {
    private final String board;
    private final UUID exchange;
    private final Instant deadline;
    private final Instant expires;
    private final Duration timeout;
    private final List<ResourceWait> waits = new ArrayList<>();
    private Instant waitingSince;
    private boolean closed;
    private UUID lease;
    private UUID released;
    private UUID delegated;

    public boolean available() {
      synchronized (ResourceLeaseManager.this) {
        return !closed && clock.instant().isBefore(expires);
      }
    }

    public Optional<UUID> acquire() throws InterruptedException {
      if (service.isPresent()) {
        final Build build = new Build(board, exchange, timeout, expires);
        final String id = service.get().resources("acquire", AgentJson.encode(build));
        synchronized (ResourceLeaseManager.this) {
          if (id.isEmpty()) {
            return Optional.empty();
          }
          if (!available()) {
            service.get().resources("close", exchange.toString());
            return Optional.empty();
          }
          delegated = UUID.fromString(id);
          return Optional.of(delegated);
        }
      }
      final Pending pending;
      synchronized (ResourceLeaseManager.this) {
        if (!available()) {
          return Optional.empty();
        }
        if (lease != null) {
          return Optional.of(lease);
        }
        pending = queue.computeIfAbsent(this, ignored -> new Pending());
        drain();
        if (queue.containsKey(this) && waitingSince == null) {
          waitingSince = clock.instant();
        }
      }
      // A transport interruption detaches only this caller. A retry joins the same entry.
      final Duration budget = Duration.between(clock.instant(), deadline);
      final boolean signalled = pending.ready().await(budget.toNanos(), TimeUnit.NANOSECONDS);
      synchronized (ResourceLeaseManager.this) {
        if (!signalled && queue.remove(this, pending)) {
          finishWait();
          pending.ready().countDown();
        }
        return pending.id().equals(lease) && available() ? Optional.of(lease) : Optional.empty();
      }
    }

    /** A retry joins the same wait. Reading a live snapshot never ends it. */
    public List<ResourceWait> waits() {
      synchronized (ResourceLeaseManager.this) {
        if (waitingSince == null) {
          return List.copyOf(waits);
        }
        final List<ResourceWait> snapshot = new ArrayList<>(waits);
        snapshot.add(currentWait());
        return List.copyOf(snapshot);
      }
    }

    private ResourceWait currentWait() {
      final Instant now = clock.instant();
      return new ResourceWait(waitingSince, now.isAfter(deadline) ? deadline : now);
    }

    private void finishWait() {
      if (waitingSince != null) {
        waits.add(currentWait());
        waitingSince = null;
      }
    }

    public boolean release(UUID id) {
      synchronized (ResourceLeaseManager.this) {
        if (!available()) {
          return false;
        }
        if (service.isPresent()) {
          if (!id.equals(delegated)) {
            return delegated == null && id.equals(released);
          }
          service.get().resources("close", exchange.toString());
          released = delegated;
          delegated = null;
          return true;
        }
        if (!id.equals(lease)) {
          return lease == null && id.equals(released);
        }
        released = lease;
        lease = null;
        holders--;
        drain();
        return true;
      }
    }

    @Override
    public void close() {
      service.ifPresent(client -> client.resources("close", exchange.toString()));
      synchronized (ResourceLeaseManager.this) {
        closed = true;
        final Pending pending = queue.remove(this);
        if (pending != null) {
          finishWait();
          pending.ready().countDown();
        }
        if (lease != null) {
          lease = null;
          holders--;
        }
        drain();
      }
    }
  }
}
