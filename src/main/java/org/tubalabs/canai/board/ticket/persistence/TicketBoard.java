package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Consumer;
import lombok.Getter;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketWorkflowChange;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketTransactions;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;

@Accessors(fluent = true)
@Slf4j
final class TicketBoard implements TicketRecordStore {
  volatile Set<TicketId> unfinishedMerge = Set.of();
  IoSupplier<Boolean> yoloEnabled = () -> false;
  Consumer<TicketId> beforeWrite = ignored -> {};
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
  final PublishedTickets view;
  final TicketCache cache;
  private final Clock clock;
  private final TicketLocks locks = new TicketLocks();
  private final ReentrantReadWriteLock indexLock = new ReentrantReadWriteLock();

  TicketBoard(Path checkout, Clock clock, IoSupplier<BoardSettingsDbo> defaults,
      TicketDocuments documents) throws IOException {
    this(new TicketFiles(checkout), clock, defaults, documents, null);
    locations.refresh(writes);
    cache.refresh(true, false, true);
  }

  TicketBoard(TicketBoard source, IoSupplier<BoardSettingsDbo> defaults, TicketDocuments documents,
      PublishedTickets view) {
    this(new PublishedFiles(source.files, view), source.clock, defaults, documents, view);
  }

  private TicketBoard(TicketFiles files, Clock clock, IoSupplier<BoardSettingsDbo> defaults,
      TicketDocuments documents, PublishedTickets view) {
    this.clock = clock;
    this.files = files;
    this.view = view;
    timeLog = new TicketTimeLog(new ChildRecords<>(this, documents.ticketTimes()));
    writes = new TicketTransactions(files, clock, this::committed, id -> beforeWrite.accept(id));
    problems = new TicketProblems(files.root());
    locations = new TicketLocations(files, problems);
    headers = new TicketHeaders(files, locations, problems, defaults);
    cache = view == null ? new TicketCache(this, documents, clock) : null;
  }

  private void committed(TicketId id, Optional<Path> directory) {
    headers.invalidate(id);
    directory.ifPresentOrElse(path -> locations.published(id, path), () -> locations.deleted(id));
    cache.committed(id, directory);
  }

  synchronized void pointersChanged() {
    try {
      cache.pointers(TicketPointers.load(files));
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not refresh board pointers", e);
    }
  }

  /** Serialize a reviewed graph change with ticket edits, worker claims and Git checkpoints. */
  <T> T exclusive(IoSupplier<T> operation) throws IOException {
    if (view != null) {
      throw new UnsupportedOperationException("Cannot mutate a published ticket view.");
    }
    if (!indexLock.writeLock().tryLock()) {
      throw new TicketOptimisticLockingException("The board is busy. Try confirming again.");
    }
    try {
      return operation.get();
    } finally {
      indexLock.writeLock().unlock();
    }
  }

  boolean checkpoint(IoSupplier<Boolean> operation) throws IOException {
    if (!indexLock.writeLock().tryLock()) {
      return false;
    }
    try {
      return unfinishedMerge.isEmpty() && operation.get();
    } finally {
      indexLock.writeLock().unlock();
    }
  }

  boolean tryWriting(List<TicketId> ids, IoSupplier<Boolean> operation) throws IOException {
    if (!indexLock.readLock().tryLock()) {
      return false;
    }
    try {
      return locks.tryWriting(ids, operation);
    } finally {
      indexLock.readLock().unlock();
    }
  }

  boolean awaitCheckpoint(Duration timeout, IoSupplier<Boolean> operation) throws IOException {
    try {
      if (!indexLock.writeLock().tryLock(timeout.toNanos(), TimeUnit.NANOSECONDS)) {
        return false;
      }
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted while waiting for ticket edits.", e);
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
      cache.invalidateScans();
      locations.refresh(writes);
      files.clearEvents();
      headers.clear();
      cache.refresh(true, true, true);
      cache.invalidateScans();
    } finally {
      indexLock.writeLock().unlock();
    }
  }

  @Override
  public void testingChanged(TicketId ticket) {
    try {
      testingListener.accept(ticket);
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
    if (view != null) {
      throw new UnsupportedOperationException("Cannot mutate a published ticket view.");
    }
    return indexed(() -> locks.with(id, () -> {
      try {
        return operation.get();
      } catch (final IOException e) {
        final Path pending = writes.pending(id);
        try {
          if (writes.unfinished(id)) {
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
    if (unfinishedMerge.contains(id)) {
      throw problems.invalid(locations.active(id), "Interrupted To do merge. Reopen the board "
          + "after recovering any interrupted ticket journal.", null);
    }
    final Path pending = writes.pending(id);
    problems.read(pending, () -> {
      if (writes.unfinished(id)) {
        throw new IOException("Unfinished write. Inspect the ticket's staging directory.");
      }
      return true;
    });
  }

  Path require(TicketId id) {
    if (view != null) {
      return view.require(id).directory();
    }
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
    if (view != null) {
      try {
        return operation.get();
      } catch (final IOException e) {
        throw new TicketDataException("Cannot read published ticket " + id, e);
      }
    }
    return indexed(() -> locks.read(id, operation));
  }

  Map<TicketId, UUID> activeRevisions() {
    final PublishedTickets current = view == null ? cache.view() : view;
    return current.activeRevisions();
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
    return view == null ? headers.read(directory)
        : view.require(TicketFiles.ticketId(directory)).header();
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
