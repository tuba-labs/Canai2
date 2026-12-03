package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;

/**
 * Retains a monitor only while at least one reader or writer holds or awaits it.
 */
final class TicketLocks {
  private final ConcurrentHashMap<TicketId, Monitor> monitors = new ConcurrentHashMap<>();

  <T> T with(TicketId id, IoSupplier<T> operation) throws IOException {
    final Monitor monitor = monitors.compute(id, (key, current) -> {
      final Monitor entry = current == null ? new Monitor() : current;
      entry.users++;
      return entry;
    });
    try {
      synchronized (monitor) {
        return operation.get();
      }
    } finally {
      monitors.compute(id, (key, entry) -> --entry.users == 0 ? null : entry);
    }
  }

  private static final class Monitor {
    private int users;
  }
}
