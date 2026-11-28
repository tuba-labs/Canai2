package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

final class MemoryLinks<T extends TicketChild> {
  private final ChildRecords<T> records;
  private final Function<T, String> target;
  private final BiFunction<TicketId, String, UUID> idFor;

  MemoryLinks(TicketBoard board, String folder, Class<T> type, Function<T, String> target,
      BiFunction<TicketId, String, UUID> idFor) {
    records = new ChildRecords<>(board, folder,
        new TicketDocument<>(type, "metadata.yml", Map.of()));
    this.target = target;
    this.idFor = idFor;
  }

  T add(T link) {
    return records.board().at(link.ticketId(), dir -> {
      if (find(dir, link.id(), target.apply(link)).isPresent()) {
        throw new IllegalStateException("Ticket already has this memory association.");
      }
      return records.create(dir, link);
    });
  }

  Optional<T> find(TicketId ticket, String key) {
    final UUID id = idFor.apply(ticket, key);
    return records.board().at(ticket, dir -> find(dir, id, key));
  }

  private Optional<T> find(Path dir, UUID id, String key) {
    return records.board().problems.read(records.directory(dir, id), () -> {
      final Optional<T> link = records.find(dir, id);
      if (link.isPresent() && !target.apply(link.get()).equals(key)) {
        throw new IOException("Conflicting memory association targets.");
      }
      return link;
    });
  }

  List<T> list(TicketId ticket) {
    return records.board().at(ticket, records::list);
  }

  void remove(TicketId ticket, String key) {
    final UUID id = idFor.apply(ticket, key);
    records.board().at(ticket, dir -> {
      final Optional<T> link = find(dir, id, key);
      if (link.isPresent()) {
        records.delete(dir, link.get(), Set.of("metadata.yml"));
      }
      return null;
    });
  }
}
