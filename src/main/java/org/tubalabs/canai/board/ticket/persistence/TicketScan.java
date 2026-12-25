package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;

/** Gather changes off the publication path. Never hold an index lock across an archive walk. */
final class TicketScan {
  final PublishedTickets base;
  final Map<TicketId, CachedTicket> changes = new ConcurrentHashMap<>();
  final Set<TicketId> deletions = new HashSet<>();
  final Set<TicketId> superseded = new HashSet<>();
  final Set<TicketId> failed = ConcurrentHashMap.newKeySet();
  TicketPointers pointers;
  private final TicketBoard board;
  private final TicketLoader loader;
  private final TicketFiles files;
  private final Map<TicketId, Path> paths = new HashMap<>();
  private final boolean force;
  private boolean reload;
  private final Consumer<TicketScan> progress;

  TicketScan(TicketBoard board, TicketLoader loader, PublishedTickets base, boolean force,
      Consumer<TicketScan> progress) {
    this.progress = progress;
    this.board = board;
    this.loader = loader;
    this.base = base;
    this.force = force;
    files = board.files();
    pointers = base.pointers();
  }

  void collect(boolean active, boolean archive, boolean reload) throws IOException {
    this.reload = reload;
    files.requireDirectory(files.root().getParent());
    if (active) {
      enumerate(files.activeTickets());
      enumerate(files.privateTickets());
      pointers = TicketPointers.load(files);
    }
    if (archive) {
      for (final Path root : files.archives()) {
        collectArchive(root);
      }
    }
    if (active) {
      removed(base.active().keySet());
    }
    if (archive) {
      removed(base.archive().keySet());
    }
    removed(base.uncached());
    if (paths.size() < 100 || force && archive) {
      // Explicit refresh already owns the exclusive index lock on this thread.
      paths.forEach(this::inspect);
    } else {
      inspectConcurrently();
    }
  }

  private void collectArchive(Path root) throws IOException {
    for (final Path month : files.entries(root)) {
      try {
        TicketLocations.parseMonth(month);
        enumerate(month);
      } catch (final IllegalArgumentException | DateTimeParseException e) {
        board.problems.invalid(month, "Invalid archive month directory", e);
      }
    }
  }

  private void inspectConcurrently() throws IOException {
    try (final ExecutorService readers = Executors.newFixedThreadPool(4)) {
      final List<Future<?>> tasks = new ArrayList<>();
      paths.forEach((id, path) -> tasks.add(readers.submit(() -> inspect(id, path))));
      for (final Future<?> task : tasks) {
        task.get();
      }
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("Ticket reconciliation interrupted", e);
    } catch (final ExecutionException e) {
      throw new IOException("Ticket reconciliation failed", e.getCause());
    }
  }

  private void enumerate(Path parent) throws IOException {
    for (final Path path : files.entries(parent)) {
      board.inspect(path, () -> TicketFiles.ticketId(path)).ifPresent(id -> {
        if (paths.putIfAbsent(id, path) != null) {
          failed.add(id);
          board.problems.invalid(path, "Duplicate ticket ID", null);
        }
      });
    }
  }

  private void removed(Collection<TicketId> previous) throws IOException {
    for (final TicketId id : previous) {
      if (!paths.containsKey(id)) {
        // Resolve moves in the same publication, even when only one index is due.
        final Path active = board.locations.active(id);
        if (files.occupied(active)) {
          paths.put(id, active);
        } else {
          findArchived(id);
        }
        if (!paths.containsKey(id)) {
          try {
            board.reading(id, () -> {
              board.checkPending(id);
              deletions.add(id);
              return null;
            });
          } catch (final TicketStorageException e) {
            failed.add(id);
          }
        }
      }
    }
  }

  private void findArchived(TicketId id) throws IOException {
    for (final Path root : files.archives()) {
      for (final Path month : files.entries(root)) {
        final Path path = month.resolve(id.value());
        if (files.occupied(path)) {
          paths.put(id, path);
          return;
        }
      }
    }
  }

  private void inspect(TicketId id, Path path) {
    if (failed.contains(id)) {
      return;
    }
    try {
      final CachedTicket previous = base.get(id);
      final CachedTicket next = board.reading(id, () -> {
        board.checkPending(id);
        final Path known = force || previous == null
            ? board.locations.find(id).orElse(path) : previous.directory();
        if (!known.equals(path) && files.occupied(known)) {
          throw new IOException("Duplicate ticket ID");
        }
        return loader.load(path, reload ? null : previous, reload);
      });
      if (previous != next || base.unavailable().contains(id)) {
        changes.put(id, next);
      }
      progress.accept(this);
    } catch (final TicketStorageException | IllegalArgumentException e) {
      failed.add(id);
      board.problems.invalid(path, "Could not refresh ticket. " + e.getMessage(), e);
    }
  }
}
