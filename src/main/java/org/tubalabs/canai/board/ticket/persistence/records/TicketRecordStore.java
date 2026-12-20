package org.tubalabs.canai.board.ticket.persistence.records;

import java.io.IOException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketWorkflowChange;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.persistence.TicketTimeLog;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketTransactions;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;

/** Shared access for repositories that store records inside a ticket directory. */
public interface TicketRecordStore {
  /** Resolves the current ticket directory and holds its lock throughout the operation. */
  <T> T at(TicketId id, DirectoryOperation<T> operation);

  /** Pure reads can share the ticket with other readers. A write cannot upgrade this lock. */
  <T> T readAt(TicketId id, DirectoryOperation<T> operation);

  <T> List<T> rows(Path directory, DirectoryOperation<T> read);

  <T> T read(Path path, IoSupplier<T> operation);

  <T> Optional<T> inspect(Path path, IoSupplier<T> operation);

  TicketMetadata metadata(Path directory);

  TicketTimeLog timeLog();

  /** Publishes a ready flag change together with the child that queued or consumed it. */
  default long stageReadiness(TicketWrite write, Path directory, boolean ready) throws IOException {
    final TicketMetadata current = metadata(directory);
    if (current.ready() == ready) {
      return current.version();
    }
    final long version = Math.incrementExact(current.version());
    write.yaml("ticket.yml", current.toBuilder().ready(ready).version(version).build());
    if (ready) {
      timeLog().stage(write, current.id(), version, now(), Phase.QUEUED);
    }
    return version;
  }

  TicketFiles files();

  TicketTransactions writes();

  OffsetDateTime now();

  /** Called under the ticket lock after a testing change has committed. */
  void testingChanged(TicketId ticket);

  /** After the journal closes, while the committed workflow evidence is still current. */
  void workflowChanged(TicketWorkflowChange change);

  @FunctionalInterface
  interface DirectoryOperation<T> {
    T apply(Path directory) throws IOException;
  }
}
