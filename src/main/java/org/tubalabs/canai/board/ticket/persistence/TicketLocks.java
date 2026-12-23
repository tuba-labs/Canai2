package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;

/**
 * Retains a monitor only while at least one reader or writer holds or awaits it.
 */
final class TicketLocks {
  private final ConcurrentHashMap<TicketId, Monitor> monitors = new ConcurrentHashMap<>();

  <T> T with(TicketId id, IoSupplier<T> operation) throws IOException {
    return acquire(id, true, operation);
  }

  <T> T read(TicketId id, IoSupplier<T> operation) throws IOException {
    return acquire(id, false, operation);
  }

  private <T> T acquire(TicketId id, boolean write, IoSupplier<T> operation) throws IOException {
    final Monitor monitor = retain(id);
    try {
      final ReentrantReadWriteLock lock = monitor.lock;
      if (write && lock.getReadHoldCount() > 0 && !lock.isWriteLockedByCurrentThread()) {
        throw new IllegalStateException("Cannot write inside a ticket snapshot.");
      }
      final Lock access = write ? lock.writeLock() : lock.readLock();
      access.lock();
      try {
        return operation.get();
      } finally {
        access.unlock();
      }
    } finally {
      release(id);
    }
  }

  // Never wait for a ticket owner under the catalog or publication lock.
  boolean tryWriting(List<TicketId> ids, IoSupplier<Boolean> operation) throws IOException {
    final List<Monitor> acquired = new ArrayList<>();
    try {
      for (final TicketId id : ids) {
        final Monitor monitor = retain(id);
        if (!monitor.lock.writeLock().tryLock()) {
          release(id);
          return false;
        }
        acquired.add(monitor);
      }
      return operation.get();
    } finally {
      for (int i = acquired.size() - 1; i >= 0; i--) {
        acquired.get(i).lock.writeLock().unlock();
        release(ids.get(i));
      }
    }
  }

  private Monitor retain(TicketId id) {
    return monitors.compute(id, (key, current) -> {
      final Monitor entry = current == null ? new Monitor() : current;
      entry.users++;
      return entry;
    });
  }

  private void release(TicketId id) {
    monitors.compute(id, (key, entry) -> --entry.users == 0 ? null : entry);
  }

  private static final class Monitor {
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock(true);
    private int users;
  }
}
