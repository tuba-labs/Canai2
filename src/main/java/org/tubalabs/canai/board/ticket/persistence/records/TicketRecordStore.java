package org.tubalabs.canai.board.ticket.persistence.records;

import java.io.IOException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketTransactions;

/** Shared access for repositories that store records inside a ticket directory. */
public interface TicketRecordStore {
  /** Resolves the current ticket directory and holds its lock throughout the operation. */
  <T> T at(TicketId id, DirectoryOperation<T> operation);

  <T> List<T> rows(Path directory, DirectoryOperation<T> read);

  <T> T read(Path path, IoSupplier<T> operation);

  <T> Optional<T> inspect(Path path, IoSupplier<T> operation);

  TicketMetadata metadata(Path directory);

  TicketFiles files();

  TicketTransactions writes();

  OffsetDateTime now();

  @FunctionalInterface
  interface DirectoryOperation<T> {
    T apply(Path directory) throws IOException;
  }
}
