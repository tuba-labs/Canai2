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
  private Map<TicketId, CachedTicket> active;
  private Map<TicketId, CachedTicket> archive;
  private Set<TicketId> unavailable;

  TicketPublication(PublishedTickets current) {
    this.current = current;
  }

  void change(TicketId id, CachedTicket next, boolean failed) {
    if (failed && current.get(id) != null) {
      return;
    }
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
    if (next == current.get(id)) {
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
        && current.pointers().equals(pointers) && current.loaded() == loaded) {
      return current;
    }
    return new PublishedTickets(active == null ? current.active() : Map.copyOf(active),
        archive == null ? current.archive() : Map.copyOf(archive),
        unavailable == null ? current.unavailable() : Set.copyOf(unavailable),
        pointers, loaded, UUID.randomUUID());
  }
}
