package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;

/**
 * Independent UUID-addressed child directories. Call under the owning ticket's lock.
 */
record ChildRecords<T extends TicketChild>(TicketBoard board, String folder,
                                           TicketDocument<T> document) {
  Path directory(Path ticket, UUID id) {
    return ticket.resolve(folder).resolve(id.toString());
  }

  Optional<T> find(Path ticket, UUID id) {
    final Path dir = directory(ticket, id);
    return board.problems.read(dir, () -> board.files.directory(dir)
        ? Optional.of(read(ticket, dir)) : Optional.empty());
  }

  T require(Path ticket, UUID id) {
    return find(ticket, id).orElseThrow(() -> new NoSuchElementException("Unknown " + folder
        + " record " + id));
  }

  List<T> list(Path ticket) {
    return board.rows(ticket.resolve(folder), dir -> read(ticket, dir));
  }

  private T read(Path ticket, Path dir) throws IOException {
    final UUID id = TicketFields.uuid(dir.getFileName().toString());
    final T record = document.read(board.files, dir);
    if (!record.ticketId().value().equals(ticket.getFileName().toString())
        || !record.id().equals(id)) {
      throw new IOException("Child identity differs from its directory.");
    }
    return record;
  }

  T create(Path ticket, T record) throws IOException {
    try (final TicketWrite write = board.writes.begin(record.ticketId(),
        directory(ticket, record.id()))) {
      document.stage(write, record);
      write.create();
    }
    return record;
  }

  T update(Path ticket, T record, Optional<T> before) throws IOException {
    try (final TicketWrite write = board.writes.begin(record.ticketId(),
        directory(ticket, record.id()))) {
      document.stage(write, record, before);
      write.update();
    }
    return record;
  }

  void delete(Path ticket, T record, Set<String> files) throws IOException {
    board.writes.delete(record.ticketId(), directory(ticket, record.id()), files);
  }

  static TicketId ticketId(Path ticket) {
    return new TicketId(ticket.getFileName().toString());
  }
}
