package org.tubalabs.canai.board.ticket.persistence.memory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;

final class MemoryLinks<T extends TicketChild> {
  private final ChildRecords<T> records;
  private final Function<T, String> target;
  private final BiFunction<TicketId, String, UUID> idFor;

  MemoryLinks(TicketRecordStore board, TicketDocument<T> document, Function<T, String> target,
      BiFunction<TicketId, String, UUID> idFor) {
    records = new ChildRecords<>(board, document);
    this.target = target;
    this.idFor = idFor;
  }

  void stage(TicketWrite write, T link) throws IOException {
    records.stage(write, link, Optional.empty());
  }

  void stageRemoval(TicketWrite write, UUID id) {
    records.stageRemoval(write, id);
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
    return records.board().read(records.directory(dir, id), () -> {
      final Optional<T> link = records.find(dir, id);
      if (link.isPresent() && !target.apply(link.get()).equals(key)) {
        throw new IOException("Conflicting memory association targets.");
      }
      return link;
    });
  }

  List<T> list(TicketId ticket) {
    return records.list(ticket);
  }

  void remove(TicketId ticket, String key) {
    final UUID id = idFor.apply(ticket, key);
    records.board().at(ticket, dir -> {
      final Optional<T> link = find(dir, id, key);
      if (link.isPresent()) {
        records.delete(dir, link.get());
      }
      return null;
    });
  }
}
