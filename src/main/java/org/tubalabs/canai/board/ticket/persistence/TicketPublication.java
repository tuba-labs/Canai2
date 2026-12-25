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

  TicketPublication(PublishedTickets current) {
    this.current = current;
    active = current.active().builder();
    archive = current.archive().builder();
    activeRevisions = current.activeRevisions().builder();
    unavailable = current.unavailable().builder();
  }

  void change(TicketId id, CachedTicket next, boolean failed) {
    if (failed) {
      // Keep the last good record while reconciliation is pending.
      if (!active.containsKey(id) && !archive.containsKey(id)) {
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
        && nextUnavailable == current.unavailable() && current.pointers().equals(pointers)
        && current.loaded() == loaded) {
      return current;
    }
    return new PublishedTickets(nextActive, nextArchive, activeRevisions.build(), nextUnavailable,
        pointers, loaded, UUID.randomUUID());
  }
}
