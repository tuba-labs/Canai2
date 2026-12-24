package org.tubalabs.canai.board.ticket.persistence;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.tubalabs.canai.tools.StrictDouble.strict;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;

/** A child repository per document type. The parent ticket owns the lock. */
final class MemoryChildren<T extends TicketChild> {
  private final MemoryRecords records;
  private final Map<TicketId, Map<UUID, T>> rows = new ConcurrentHashMap<>();
  @SuppressWarnings("unchecked")
  final ChildRecords<T> repository = strict(ChildRecords.class);

  MemoryChildren(MemoryRecords records) {
    this.records = records;
    doAnswer(call -> list(call.getArgument(0))).when(repository).list(any(TicketId.class));
    doAnswer(call -> list(call.getArgument(0))).when(repository).requireAll(any(TicketId.class));
    doAnswer(call -> find(call.getArgument(0), call.getArgument(1)))
        .when(repository).find(any(TicketId.class), any());
    doAnswer(call -> create(call.getArgument(0), call.getArgument(1)))
        .when(repository).create(any(TicketId.class), any());
    doAnswer(call -> edit(call.getArgument(0), call.getArgument(1), call.getArgument(2)))
        .when(repository).edit(any(), any(), any());
  }

  void initialize(T child) {
    rows.computeIfAbsent(child.ticketId(), ignored -> new LinkedHashMap<>())
        .put(child.id(), child);
  }

  private List<T> list(TicketId id) {
    return records.read(id, () -> {
      records.require(id);
      return List.copyOf(rows.getOrDefault(id, Map.of()).values());
    });
  }

  private Optional<T> find(TicketId id, UUID key) {
    return records.read(id, () -> {
      records.require(id);
      return Optional.ofNullable(rows.getOrDefault(id, Map.of()).get(key));
    });
  }

  private T create(TicketId id, Supplier<T> factory) {
    return records.write(id, () -> {
      final T child = factory.get();
      if (!id.equals(child.ticketId()) || find(id, child.id()).isPresent()) {
        throw new IllegalArgumentException("Wrong ticket or duplicate child.");
      }
      initialize(child);
      return child;
    });
  }

  private T edit(TicketId id, UUID key, UnaryOperator<T> change) {
    return records.write(id, () -> {
      final T updated = change.apply(find(id, key).orElseThrow());
      if (!id.equals(updated.ticketId()) || !key.equals(updated.id())) {
        throw new IllegalArgumentException("An edit must preserve the record's identity.");
      }
      initialize(updated);
      return updated;
    });
  }
}
