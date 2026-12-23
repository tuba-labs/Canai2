package org.tubalabs.canai.board.ticket.persistence.records;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;

/**
 * UUID-addressed records in one checkout. Ticket ID operations acquire the lock.
 * Path and staging operations join a transaction already held by the caller.
 */
public record ChildRecords<T extends TicketChild>(TicketRecordStore board,
                                                  TicketDocument<T> document) {
  public Path directory(Path parent, UUID id) {
    return parent.resolve(document.folder()).resolve(id.toString());
  }

  public Optional<T> find(TicketId ticket, UUID id) {
    return board.readAt(ticket, dir -> find(dir, id));
  }

  public Optional<T> find(Path ticket, UUID id) {
    final Path dir = directory(ticket, id);
    return board.read(dir, () -> board.files().directory(dir)
        ? Optional.of(read(TicketFiles.ticketId(ticket), dir)) : Optional.empty());
  }

  public T require(Path ticket, UUID id) {
    return find(ticket, id).orElseThrow(() -> new NoSuchElementException(
        "Unknown " + document.folder() + " record " + id));
  }

  /** Scheduling and recovery must fail closed if even one record cannot be read. */
  public List<T> requireAll(TicketId ticket) {
    return board.readAt(ticket, this::requireAll);
  }

  public List<T> requireAll(Path directory) {
    final TicketId ticket = TicketFiles.ticketId(directory);
    final Path parent = directory.resolve(document.folder());
    return board.read(parent, () -> {
      final List<T> records = new ArrayList<>();
      for (final Path child : board.files().entries(parent)) {
        records.add(read(ticket, child));
      }
      return List.copyOf(records);
    });
  }

  public List<T> list(TicketId ticket) {
    return board.readAt(ticket, dir ->
        board.rows(dir.resolve(document.folder()), child -> read(ticket, child)));
  }

  public T read(TicketId ticket, Path dir) throws IOException {
    final UUID id = TicketFields.uuid(dir.getFileName().toString());
    return validateIdentity(ticket, id, document.read(board.files(), dir));
  }

  public <M extends TicketChild> M metadata(TicketId ticket, Path dir, Class<M> type)
      throws IOException {
    final UUID id = TicketFields.uuid(dir.getFileName().toString());
    return validateIdentity(ticket, id, document.metadata(board.files(), dir, type));
  }

  private static <R extends TicketChild> R validateIdentity(TicketId ticket, UUID id, R record)
      throws IOException {
    if (!record.ticketId().equals(ticket) || !record.id().equals(id)) {
      throw new IOException("Child identity differs from its directory.");
    }
    return record;
  }

  public T create(TicketId ticket, Supplier<T> factory) {
    return board.at(ticket, dir -> create(dir, factory.get()));
  }

  public T create(Path ticket, T record) throws IOException {
    try (final TicketWrite write = board.writes().begin(record.ticketId(),
        directory(ticket, record.id()))) {
      document.stage(write.content(), record, Optional.empty());
      write.create();
    }
    return record;
  }

  public void stage(TicketWrite write, T record, Optional<T> before) throws IOException {
    document.stage(write.child(document.folder(), record.id()), record, before);
  }

  public void stageRemoval(TicketWrite write, UUID id) {
    write.removeChild(document.folder(), id);
  }

  public T edit(TicketId ticket, UUID id, UnaryOperator<T> edit) {
    return board.at(ticket, dir -> {
      final T previous = require(dir, id);
      final T updated = edit.apply(previous);
      if (!updated.id().equals(id) || !updated.ticketId().equals(ticket)) {
        throw new IllegalArgumentException("An edit must preserve the record's identity.");
      }
      return update(dir, updated, Optional.of(previous));
    });
  }

  public T update(Path ticket, T record, Optional<T> before) throws IOException {
    try (final TicketWrite write = board.writes().begin(record.ticketId(),
        directory(ticket, record.id()))) {
      document.stage(write.content(), record, before);
      write.update();
    }
    return record;
  }

  public void delete(Path ticket, T record, String... additional) throws IOException {
    board.writes().delete(record.ticketId(), directory(ticket, record.id()),
        document.filenames(additional));
  }

  public void delete(TicketId ticket, UUID id) {
    board.at(ticket, dir -> {
      delete(dir, require(dir, id));
      return null;
    });
  }
}
