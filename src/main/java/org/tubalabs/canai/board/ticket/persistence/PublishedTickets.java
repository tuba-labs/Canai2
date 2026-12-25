package org.tubalabs.canai.board.ticket.persistence;

import static kotlinx.collections.immutable.ExtensionsKt.persistentHashMapOf;
import static kotlinx.collections.immutable.ExtensionsKt.persistentHashSetOf;

import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import kotlinx.collections.immutable.PersistentMap;
import kotlinx.collections.immutable.PersistentSet;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;

/** One immutable publication. Only history queries need both indexes. */
record PublishedTickets(PersistentMap<TicketId, CachedTicket> active,
                        PersistentMap<TicketId, CachedTicket> archive,
                        PersistentMap<TicketId, UUID> activeRevisions,
                        PersistentSet<TicketId> unavailable, TicketPointers pointers,
                        boolean loaded, UUID revision) {
  private static final Comparator<TicketId> ORDER = Comparator.comparing(TicketId::value);

  static PublishedTickets empty() {
    return new PublishedTickets(persistentHashMapOf(), persistentHashMapOf(),
        persistentHashMapOf(), persistentHashSetOf(), TicketPointers.EMPTY, false,
        UUID.randomUUID());
  }

  CachedTicket get(TicketId id) {
    final CachedTicket ticket = active.get(id);
    return ticket == null ? archive.get(id) : ticket;
  }

  CachedTicket require(TicketId id) {
    final CachedTicket ticket = get(id);
    if (ticket == null) {
      if (unavailable.contains(id) || !loaded) {
        throw new TicketDataException("Ticket history unavailable for " + id);
      }
      throw new NoSuchElementException("Unknown ticket " + id);
    }
    return ticket;
  }

  void requireHistory() {
    if (!loaded) {
      throw new TicketStorageException("Ticket history is loading. Try again shortly.");
    }
  }

  List<TicketId> allIds() {
    requireHistory();
    return knownIds();
  }

  List<TicketId> knownIds() {
    return Stream.of(active.keySet(), archive.keySet(), unavailable).flatMap(Set::stream)
        .sorted(ORDER).toList();
  }

  List<YearMonth> months() {
    requireHistory();
    return archive.values().stream().map(ticket -> month(ticket.header()))
        .distinct().sorted(Comparator.reverseOrder()).toList();
  }

  List<TicketMetadata> headers() {
    return Stream.concat(list(null).stream(), archive.values().stream().map(CachedTicket::header)
        .sorted(Comparator.comparing(PublishedTickets::month).reversed()
            .thenComparing(TicketMetadata::id, ORDER))).toList();
  }

  List<TicketMetadata> list(YearMonth month) {
    if (month != null) {
      requireHistory();
    }
    return (month == null ? active : archive).values().stream().map(CachedTicket::header)
        .filter(header -> month == null || month(header).equals(month))
        .sorted(Comparator.comparing(TicketMetadata::id, ORDER)).toList();
  }

  private static YearMonth month(TicketMetadata header) {
    return YearMonth.from(header.completed().orElseThrow());
  }
}
