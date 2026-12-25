package org.tubalabs.canai.board.ticket.persistence;

import java.util.UUID;
import kotlinx.collections.immutable.PersistentMap;
import kotlinx.collections.immutable.PersistentSet;
import org.tubalabs.canai.board.ticket.TicketId;

/** Builders share untouched hash trie branches and reuse private branches throughout a scan. */
final class TicketPublication {
  private final PublishedTickets current;
  private final PersistentMap.Builder<TicketId, CachedTicket> active;
  private final PersistentMap.Builder<TicketId, CachedTicket> archive;
  private final PersistentMap.Builder<TicketId, UUID> activeRevisions;
  private final PersistentSet.Builder<TicketId> unavailable;
  private final ReleaseIndexUpdate releases;
  private boolean activeScanFailed;
  private boolean archiveScanFailed;

  TicketPublication(PublishedTickets current) {
    this.current = current;
    active = current.active().builder();
    archive = current.archive().builder();
    activeRevisions = current.activeRevisions().builder();
    unavailable = current.unavailable().builder();
    releases = new ReleaseIndexUpdate(current.memberships());
    activeScanFailed = current.activeScanFailed();
    archiveScanFailed = current.archiveScanFailed();
  }

  void scanned(boolean active, boolean archive, boolean failed) {
    if (active) {
      activeScanFailed = failed;
    }
    if (archive) {
      archiveScanFailed = failed;
    }
  }

  void change(TicketId id, CachedTicket next, boolean failed) {
    final CachedTicket previous = current.get(id);
    releases.replace(current.unavailable().contains(id) ? null : previous, next);
    if (failed) {
      // Retain display data, but withdraw unconfirmed memberships until recovery.
      if (previous == null || !previous.members().isEmpty()) {
        unavailable.add(id);
      }
      return;
    }
    unavailable.remove(id);
    if (next == null) {
      removeActive(id);
      archive.remove(id);
    } else if (next.archived()) {
      if (archive.put(id, next) == null) {
        removeActive(id);
      }
    } else {
      if (active.put(id, next) == null) {
        archive.remove(id);
      }
      activeRevisions.put(id, next.revision());
    }
  }

  private void removeActive(TicketId id) {
    if (active.remove(id) != null) {
      activeRevisions.remove(id);
    }
  }

  PublishedTickets finish(TicketPointers pointers, boolean loaded) {
    final PersistentMap<TicketId, CachedTicket> nextActive = active.build();
    final PersistentMap<TicketId, CachedTicket> nextArchive = archive.build();
    final PersistentSet<TicketId> nextUnavailable = unavailable.build();
    if (nextActive == current.active() && nextArchive == current.archive()
        && activeScanFailed == current.activeScanFailed()
        && archiveScanFailed == current.archiveScanFailed()
        && nextUnavailable == current.unavailable() && current.pointers().equals(pointers)
        && current.loaded() == loaded) {
      return current;
    }
    return new PublishedTickets(nextActive, nextArchive, activeRevisions.build(), releases.finish(),
        nextUnavailable, pointers, loaded, activeScanFailed, archiveScanFailed, UUID.randomUUID());
  }
}
