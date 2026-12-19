package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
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
    final Monitor monitor = monitors.compute(id, (key, current) -> {
      final Monitor entry = current == null ? new Monitor() : current;
      entry.users++;
      return entry;
    });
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
      monitors.compute(id, (key, entry) -> --entry.users == 0 ? null : entry);
    }
  }

  private static final class Monitor {
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock(true);
    private int users;
  }
}
