package org.tubalabs.canai.board.ticket.persistence.files;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Function;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.TicketTransactions.CategoryDecision;

/** File publication is concurrent across tickets. Category decisions need a stable final read. */
final class TicketPublications {
  private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock(true);
  private Set<TicketId> changed;

  void publish(TicketId ticket, IoSupplier<Void> operation) throws IOException {
    lock.readLock().lock();
    try {
      if (changed != null) {
        changed.add(ticket);
      }
      operation.get();
    } finally {
      lock.readLock().unlock();
    }
  }

  /** Never wait for ticket locks here. A ticket owner may be waiting for the catalog. */
  synchronized <T> void review(IoSupplier<List<Path>> directories, Function<Path, T> read,
      CategoryDecision<T> decision) throws IOException {
    final Map<Path, T> scanned = new HashMap<>();
    final List<Path> paths = stable(() -> {
      final List<Path> initial = directories.get();
      changed = ConcurrentHashMap.newKeySet();
      return initial;
    });
    try {
      for (final Path path : paths) {
        stable(() -> {
          if (!changed.contains(TicketFiles.ticketId(path))) {
            scanned.put(path, read.apply(path));
          }
          return null;
        });
      }
      // Refresh membership as well as content for registrations, deletions and archive moves.
      stable(() -> {
        final List<Path> current = changed.isEmpty() ? paths : directories.get();
        decision.apply(current.stream().map(path -> changed.contains(TicketFiles.ticketId(path))
            ? read.apply(path) : scanned.computeIfAbsent(path, read)).toList());
        return null;
      });
    } finally {
      stable(() -> {
        changed = null;
        return null;
      });
    }
  }

  private <T> T stable(IoSupplier<T> operation) throws IOException {
    lock.writeLock().lock();
    try {
      return operation.get();
    } finally {
      lock.writeLock().unlock();
    }
  }
}
