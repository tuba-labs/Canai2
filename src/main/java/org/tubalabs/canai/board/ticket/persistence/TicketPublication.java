package org.tubalabs.canai.board.ticket.persistence;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;

/** Copy only indexes affected by this publication, at most once per scan. */
final class TicketPublication {
  private final PublishedTickets current;
  private final ReleaseIndexUpdate releases;
  private Map<TicketId, CachedTicket> active;
  private Map<TicketId, CachedTicket> archive;
  private Set<TicketId> unavailable;
  private boolean activeScanFailed;
  private boolean archiveScanFailed;

  TicketPublication(PublishedTickets current) {
    this.current = current;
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
    if (failed != current.unavailable().contains(id)) {
      if (unavailable == null) {
        unavailable = new HashSet<>(current.unavailable());
      }
      if (failed) {
        unavailable.add(id);
      } else {
        unavailable.remove(id);
      }
    }
    // Keep the last display data on failure, but never certify delivery from stale evidence.
    releases.replace(current.unavailable().contains(id) ? null : current.get(id), next);
    if (failed || next == current.get(id)) {
      return;
    }
    if (current.active().containsKey(id) || next != null && !next.archived()) {
      if (active == null) {
        active = new HashMap<>(current.active());
      }
      if (next != null && !next.archived()) {
        active.put(id, next);
      } else {
        active.remove(id);
      }
    }
    if (current.archive().containsKey(id) || next != null && next.archived()) {
      if (archive == null) {
        archive = new HashMap<>(current.archive());
      }
      if (next != null && next.archived()) {
        archive.put(id, next);
      } else {
        archive.remove(id);
      }
    }
  }

  PublishedTickets finish(TicketPointers pointers, boolean loaded) {
    if (active == null && archive == null && unavailable == null
        && activeScanFailed == current.activeScanFailed()
        && archiveScanFailed == current.archiveScanFailed()
        && current.pointers().equals(pointers) && current.loaded() == loaded) {
      return current;
    }
    return new PublishedTickets(active == null ? current.active() : Map.copyOf(active),
        archive == null ? current.archive() : Map.copyOf(archive),
        releases.finish(),
        unavailable == null ? current.unavailable() : Set.copyOf(unavailable),
        pointers, loaded, activeScanFailed, archiveScanFailed, UUID.randomUUID());
  }
}
