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
import org.tubalabs.canai.board.CacheLifetimesDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;

/** A volatile reference pins both indexes and the board-wide pointers for an entire request. */
@Slf4j
final class TicketCache {
  private final TicketBoard board;
  private final TicketLoader loader;
  private final Clock clock;
  private volatile PublishedTickets published = PublishedTickets.empty();
  private volatile int activeWarning = CacheLifetimesDbo.DEFAULTS.stale();
  private volatile int archiveWarning = CacheLifetimesDbo.DEFAULTS.stale();
  private volatile Instant activeSuccess;
  private volatile Instant archivePending;
  private final Set<TicketScan> scans = new HashSet<>();

  TicketCache(TicketBoard board, TicketDocuments documents, Clock clock) {
    this.board = board;
    this.clock = clock;
    loader = new TicketLoader(board, documents);
    activeSuccess = clock.instant();
  }

  PublishedTickets view() {
    return published;
  }

  void warningThresholds(int activeSeconds, int stalledSeconds) {
    activeWarning = activeSeconds;
    archiveWarning = stalledSeconds;
  }

  boolean stale() {
    final Instant now = clock.instant();
    return !now.isBefore(activeSuccess.plusSeconds(activeWarning))
        || archiveDelayed(now);
  }

  private boolean archiveDelayed(Instant now) {
    final Instant since = archivePending;
    return since != null && !now.isBefore(since.plusSeconds(archiveWarning));
  }

  void committed(TicketId id, Optional<Path> path) {
    try {
      final CachedTicket next = path.isEmpty() ? null : loader.load(path.orElseThrow(), null);
      synchronized (this) {
        // Also covers a directory discovered and deleted since the scan started.
        scans.forEach(scan -> scan.superseded.add(id));
        final TicketPublication update = new TicketPublication(published);
        update.change(id, next, false);
        published = update.finish(published.pointers(), published.loaded());
      }
    } catch (final IOException | RuntimeException e) {
      // The journal is already committed. A display failure must never trigger a write retry.
      invalidateScans();
      log.warn("Could not refresh published ticket {}", id, e);
    }
  }

  synchronized void pointers(TicketPointers pointers) {
    published = new TicketPublication(published).finish(pointers, published.loaded());
  }

  synchronized void invalidateScans() {
    scans.clear();
  }

  private synchronized TicketScan begin(boolean archive, boolean force) {
    final boolean track = archive && archivePending == null;
    if (track) {
      archivePending = clock.instant();
    }
    final TicketScan scan = new TicketScan(board, loader, published, force, track
        ? this::archiveProgress : ignored -> {});
    scans.add(scan);
    return scan;
  }

  private void archiveProgress(TicketScan scan) {
    synchronized (this) {
      if (scans.contains(scan) && scan.failed.isEmpty()) {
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
    final TicketScan scan = board.indexed(() -> begin(archive, force));
    try {
      scan.collect(active, archive, reload);
      board.indexed(() -> {
        publish(scan, active, archive);
        return null;
      });
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not reconcile ticket display data", e);
    } finally {
      synchronized (this) {
        scans.remove(scan);
      }
    }
  }

  private synchronized void publish(TicketScan scan, boolean active, boolean archive) {
    if (!scans.remove(scan)) {
      return;
    }
    scan.superseded.forEach(id -> {
      scan.changes.remove(id);
      scan.deletions.remove(id);
      scan.failed.remove(id);
    });
    final PublishedTickets current = published;
    final TicketPublication update = new TicketPublication(current);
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
    published = update.finish(pointers, current.loaded() || archive || !board.locations.hasArchive());
    if (scan.failed.isEmpty()) {
      if (active) {
        activeSuccess = clock.instant();
      }
      if (archive) {
        archivePending = null;
      }
    }
  }
}
