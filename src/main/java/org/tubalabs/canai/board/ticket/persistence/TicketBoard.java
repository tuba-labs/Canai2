package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketStorageException;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketTransactions;

final class TicketBoard {
  final TicketFiles files;
  final TicketTransactions writes;
  final TicketProblems problems;
  final TicketLocations locations;
  final TicketHeaders headers;
  private final Clock clock;
  private final TicketLocks locks = new TicketLocks();
  private final ReentrantReadWriteLock indexLock = new ReentrantReadWriteLock();

  TicketBoard(Path checkout, Clock clock) throws IOException {
    this.clock = clock;
    files = new TicketFiles(checkout);
    writes = new TicketTransactions(files);
    problems = new TicketProblems(files.root());
    locations = new TicketLocations(files, problems);
    headers = new TicketHeaders(files, locations, problems);
    refresh();
  }

  void refresh() {
    indexLock.writeLock().lock();
    try {
      locations.refresh(writes);
      headers.clear();
    } finally {
      indexLock.writeLock().unlock();
    }
  }

  OffsetDateTime now() {
    return OffsetDateTime.now(clock);
  }

  <T> T indexed(IoSupplier<T> operation) {
    indexLock.readLock().lock();
    try {
      return operation.get();
    } catch (final IOException e) {
      throw new TicketStorageException("Ticket repository operation failed: " + e.getMessage(), e);
    } finally {
      indexLock.readLock().unlock();
    }
  }

  <T> T locked(TicketId id, IoSupplier<T> operation) {
    return indexed(() -> locks.with(id, () -> {
      try {
        return operation.get();
      } catch (final IOException e) {
        final Path pending = writes.pending(id);
        try {
          if (files.occupied(pending)) {
            problems.invalid(pending, "Unfinished write. Inspect the staged files.", e);
          }
        } catch (final IOException inspectionFailure) {
          e.addSuppressed(inspectionFailure);
        }
        throw e;
      }
    }));
  }

  void checkPending(TicketId id) {
    final Path pending = writes.pending(id);
    problems.read(pending, () -> {
      if (files.directory(pending)) {
        throw new IOException("Unfinished write. Inspect the ticket's staging directory.");
      }
      return true;
    });
  }

  Path require(TicketId id) {
    checkPending(id);
    final Path directory = locations.find(id)
        .orElseThrow(() -> new NoSuchElementException("Unknown ticket " + id));
    return problems.read(directory, () -> {
      files.requireFile(directory.resolve("ticket.yml"));
      return directory;
    });
  }

  <T> T at(TicketId id, DirectoryRead<T> operation) {
    return locked(id, () -> operation.read(require(id)));
  }

  <T> List<T> rows(Path parent, DirectoryRead<T> read) {
    final List<Path> entries = problems.inspect(parent, () -> files.entries(parent))
        .orElse(List.of());
    return entries.stream()
        .flatMap(entry -> problems.inspect(entry, () -> read.read(entry)).stream()).toList();
  }

  @FunctionalInterface
  interface DirectoryRead<T> {
    T read(Path directory) throws IOException;
  }
}
