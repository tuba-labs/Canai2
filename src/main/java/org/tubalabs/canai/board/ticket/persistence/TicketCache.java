package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;

/** A volatile reference pins both indexes and the board-wide pointers for an entire request. */
@Slf4j
final class TicketCache {
  private static final int STALL_SECONDS = 30;

  private final TicketBoard board;
  private final TicketLoader loader;
  private final Clock clock;
  private volatile PublishedTickets published = PublishedTickets.empty();
  private volatile Instant activePending;
  private volatile Instant archivePending;
  private final Set<TicketScan> scans = new HashSet<>();
  volatile Runnable changed = () -> {};

  TicketCache(TicketBoard board, TicketDocuments documents, Clock clock) {
    this.board = board;
    this.clock = clock;
    loader = new TicketLoader(board, documents);
  }

  private void publish(PublishedTickets next) {
    if (published != next) {
      published = next;
      try {
        changed.run();
      } catch (final RuntimeException failure) {
        log.warn("Could not signal ticket display change", failure);
      }
    }
  }

  PublishedTickets view() {
    return published;
  }

  boolean retryNeeded(boolean archive) {
    return (archive ? archivePending : activePending) != null;
  }

  boolean stale() {
    final Instant cutoff = clock.instant().minusSeconds(STALL_SECONDS);
    final Instant active = activePending;
    final Instant archive = archivePending;
    return active != null && !active.isAfter(cutoff) || archive != null && !archive.isAfter(cutoff);
  }

  void committed(TicketId id, Optional<Path> path) {
    try {
      final CachedTicket next = path.isEmpty() ? null
          : loader.load(path.orElseThrow(), published.get(id), false);
      synchronized (this) {
        // Also covers a directory discovered and deleted since the scan started.
        scans.forEach(scan -> scan.superseded.add(id));
        final TicketPublication update = new TicketPublication(published);
        update.change(id, next, false);
        publish(update.finish(published.pointers(), published.loaded()));
      }
    } catch (final IOException | RuntimeException e) {
      // The journal is already committed. A display failure must never trigger a write retry.
      publicationFailed(id);
      log.warn("Could not refresh published ticket {}", id, e);
    }
  }

  synchronized void pointers(TicketPointers pointers) {
    publish(new TicketPublication(published).finish(pointers, published.loaded()));
  }

  synchronized void invalidateScans() {
    scans.clear();
  }

  private synchronized void publicationFailed(TicketId id) {
    invalidateScans();
    if (activePending == null) {
      activePending = clock.instant();
    }
    if (archivePending == null) {
      archivePending = clock.instant();
    }
    final TicketPublication update = new TicketPublication(published);
    update.scanned(true, true, true);
    update.change(id, null, true);
    publish(update.finish(published.pointers(), published.loaded()));
  }

  private synchronized TicketScan begin(boolean active, boolean archive, boolean force) {
    final boolean trackActive = active && activePending == null;
    if (trackActive) {
      activePending = clock.instant();
    }
    final boolean trackArchive = archive && archivePending == null;
    if (trackArchive) {
      archivePending = clock.instant();
    }
    final TicketScan scan = new TicketScan(board, loader, published, force,
        current -> progress(current, trackActive, trackArchive));
    scans.add(scan);
    return scan;
  }

  private synchronized void progress(TicketScan scan, boolean active, boolean archive) {
    if (scans.contains(scan) && scan.failed.isEmpty()) {
      if (active) {
        activePending = clock.instant();
      }
      if (archive) {
        archivePending = clock.instant();
      }
    }
  }

  void reload(boolean archive) {
    refresh(!archive, archive, false, true);
  }

  void refresh(boolean active, boolean archive, boolean force) {
    refresh(active, archive, force, force);
  }

  private void refresh(boolean active, boolean archive, boolean force, boolean reload) {
    final TicketScan scan = board.indexed(() -> begin(active, archive, force));
    try {
      scan.collect(active, archive, reload);
      board.indexed(() -> {
        publish(scan, active, archive);
        return null;
      });
    } catch (final IOException | RuntimeException e) {
      synchronized (this) {
        if (scans.contains(scan)) {
          final TicketPublication update = new TicketPublication(published);
          update.scanned(active, archive, true);
          publish(update.finish(published.pointers(), published.loaded()));
        }
      }
      log.warn("Could not reconcile ticket display data", e);
    } finally {
      synchronized (this) {
        scans.remove(scan);
      }
    }
  }

  private synchronized void publish(TicketScan scan, boolean active, boolean archive) {
    if (!scans.contains(scan)) {
      return;
    }
    scan.superseded.forEach(id -> {
      scan.changes.remove(id);
      scan.deletions.remove(id);
      scan.failed.remove(id);
    });
    final PublishedTickets current = published;
    final TicketPublication update = new TicketPublication(current);
    update.scanned(active, archive, !scan.failed.isEmpty());
    for (final Map.Entry<TicketId, CachedTicket> change : scan.changes.entrySet()) {
      final TicketId id = change.getKey();
      if (current.get(id) != scan.base.get(id)) {
        continue;
      }
      final CachedTicket next = change.getValue();
      update.change(id, next, false);
      board.locations.published(id, next.directory());
      board.headers.invalidate(id);
    }
    for (final TicketId id : scan.deletions) {
      if (current.get(id) == scan.base.get(id)) {
        update.change(id, null, false);
        board.locations.deleted(id);
        board.headers.invalidate(id);
      }
    }
    for (final TicketId id : scan.failed) {
      if (current.get(id) == scan.base.get(id)) {
        update.change(id, null, true);
      }
    }
    final TicketPointers pointers = current.pointers() == scan.base.pointers()
        ? scan.pointers : current.pointers();
    publish(update.finish(pointers, current.loaded() || archive || !board.locations.hasArchive()));
    if (scan.failed.isEmpty()) {
      if (active) {
        activePending = null;
      }
      if (archive) {
        archivePending = null;
      }
    }
  }
}
