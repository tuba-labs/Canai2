package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketOriginDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;

@RequiredArgsConstructor
final class MemoryRecords {
  final Clock clock;
  final Map<TicketId, TicketDbo> tickets = new ConcurrentHashMap<>();
  final MemoryChildren<TicketOriginDbo> origins = new MemoryChildren<>(this);
  final Map<TicketId, List<TicketId>> links = new ConcurrentHashMap<>();
  final Set<UUID> batches = ConcurrentHashMap.newKeySet();
  private final TicketLocks locks = new TicketLocks();

  List<TicketId> ids() {
    return tickets.keySet().stream().sorted(Comparator.comparing(TicketId::value)).toList();
  }

  TicketDbo require(TicketId id) {
    return Optional.ofNullable(tickets.get(id)).orElseThrow(() ->
        new NoSuchElementException("Unknown ticket " + id));
  }

  <T> T read(TicketId id, IoSupplier<T> read) {
    try {
      return locks.read(id, read);
    } catch (final IOException failure) {
      throw new TicketStorageException(failure);
    }
  }

  <T> T write(TicketId id, IoSupplier<T> write) {
    try {
      return locks.with(id, write);
    } catch (final IOException failure) {
      throw new TicketStorageException(failure);
    }
  }

  Optional<String> pending(TicketId id) {
    return origins.repository.requireAll(id).stream().flatMap(origin -> origin.batch().stream())
        .filter(batch -> !batches.contains(batch)).findFirst()
        .map(batch -> "Resume Create tickets in the source investigation to finish this batch.");
  }

  TicketDbo save(TicketDbo input) {
    return write(input.id(), () -> {
      final TicketDbo current = require(input.id());
      if (pending(input.id()).isPresent() || input.version() != current.version()) {
        throw new TicketOptimisticLockingException("Stale or pending ticket " + input.id());
      }
      if (!current.created().equals(input.created())
          || !current.completed().equals(input.completed())
          || current.responseVersion() != input.responseVersion()
          || current.type() != input.type()) {
        throw new IllegalArgumentException("Changed repository-owned ticket fields.");
      }
      final int iteration = input.status() == TicketStatus.TEST
          && current.status() != TicketStatus.TEST
          ? Math.incrementExact(current.responseVersion()) : current.responseVersion();
      final Optional<OffsetDateTime> completed = input.status() == TicketStatus.DONE
          ? current.completed().or(() -> Optional.of(OffsetDateTime.now(clock))) : Optional.empty();
      final TicketDbo saved = input.toBuilder().version(Math.incrementExact(current.version()))
          .completed(completed).responseVersion(iteration).build();
      tickets.put(input.id(), saved);
      return saved;
    });
  }
}
