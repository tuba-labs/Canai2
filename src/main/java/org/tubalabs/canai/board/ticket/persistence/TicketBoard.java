package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.Getter;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketWorkflowChange;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketTransactions;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;

@Accessors(fluent = true)
@Slf4j
final class TicketBoard implements TicketRecordStore {
  Consumer<TicketId> testingListener = ignored -> {};
  Consumer<TicketWorkflowChange> workflowListener = ignored -> {};
  volatile UUID testingRevision = UUID.randomUUID();
  @Getter
  private final TicketFiles files;
  @Getter
  private final TicketTransactions writes;
  @Getter
  private final TicketTimeLog timeLog;
  final TicketProblems problems;
  final TicketLocations locations;
  final TicketHeaders headers;
  private final Clock clock;
  private final TicketLocks locks = new TicketLocks();
  private final Map<TicketId, UUID> revisions = new ConcurrentHashMap<>();
  private final ReentrantReadWriteLock indexLock = new ReentrantReadWriteLock();

  TicketBoard(Path checkout, Clock clock, IoSupplier<BoardSettingsDbo> defaults,
      TicketDocument<TicketTimeDbo> timing) throws IOException {
    this.clock = clock;
    timeLog = new TicketTimeLog(new ChildRecords<>(this, timing));
    files = new TicketFiles(checkout);
    writes = new TicketTransactions(files, clock, revisions::remove);
    problems = new TicketProblems(files.root());
    locations = new TicketLocations(files, problems);
    headers = new TicketHeaders(files, locations, problems, defaults);
    refresh();
  }

  boolean checkpoint(IoSupplier<Boolean> operation) throws IOException {
    if (!indexLock.writeLock().tryLock()) {
      return false;
    }
    try {
      return operation.get();
    } finally {
      indexLock.writeLock().unlock();
    }
  }

  void refresh() {
    indexLock.writeLock().lock();
    try {
      locations.refresh(writes);
      headers.clear();
      revisions.clear();
    } finally {
      indexLock.writeLock().unlock();
    }
  }

  @Override
  public void testingChanged(TicketId ticket) {
    try {
      testingListener.accept(ticket);
      testingRevision = UUID.randomUUID();
    } catch (final RuntimeException e) {
      log.warn("Could not record a blog update for {}", ticket, e);
    }
  }

  @Override
  public void workflowChanged(TicketWorkflowChange change) {
    try {
      workflowListener.accept(change);
    } catch (final RuntimeException failure) {
      log.warn("Could not observe workflow change for {}", change.ticket());
    }
  }

  @Override
  public OffsetDateTime now() {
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

  @Override
  public <T> T at(TicketId id, DirectoryOperation<T> operation) {
    return locked(id, () -> operation.apply(require(id)));
  }

  @Override
  public <T> T readAt(TicketId id, DirectoryOperation<T> operation) {
    return reading(id, () -> operation.apply(require(id)));
  }

  <T> T reading(TicketId id, IoSupplier<T> operation) {
    return indexed(() -> locks.read(id, operation));
  }

  Map<TicketId, UUID> activeRevisions() {
    return indexed(() -> locations.activeIds().stream().collect(Collectors.toUnmodifiableMap(
        Function.identity(), id -> revisions.computeIfAbsent(id, key -> UUID.randomUUID()))));
  }

  @Override
  public <T> List<T> rows(Path parent, DirectoryOperation<T> read) {
    final List<Path> entries = problems.inspect(parent, () -> files.entries(parent))
        .orElse(List.of());
    return entries.stream()
        .flatMap(entry -> problems.inspect(entry, () -> read.apply(entry)).stream()).toList();
  }

  @Override
  public TicketMetadata metadata(Path directory) {
    return headers.read(directory);
  }

  @Override
  public <T> T read(Path path, IoSupplier<T> operation) {
    return problems.read(path, operation);
  }

  @Override
  public <T> Optional<T> inspect(Path path, IoSupplier<T> operation) {
    return problems.inspect(path, operation);
  }
}
