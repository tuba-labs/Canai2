package org.tubalabs.canai.board.ticket.persistence.files;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Set;
import java.util.function.Consumer;
import org.tubalabs.canai.board.ticket.TicketId;

/**
 * A per-ticket workspace on the same filesystem as both active and archived records.
 */
public final class TicketTransactions {
  private final TicketFiles files;
  private final Clock clock;
  private final Path work;
  private final Consumer<TicketId> invalidate;

  public TicketTransactions(TicketFiles files) {
    this(files, Clock.systemUTC());
  }

  public TicketTransactions(TicketFiles files, Clock clock) {
    this(files, clock, id -> {});
  }

  public TicketTransactions(TicketFiles files, Clock clock, Consumer<TicketId> invalidate) {
    this.files = files;
    this.clock = clock;
    this.invalidate = invalidate;
    work = files.root().resolve(".ticket-work");
  }

  public Path pending(TicketId id) {
    return work.resolve(id.value());
  }

  public Path directory() {
    return work;
  }

  public TicketWrite begin(TicketId id, Path entity) throws IOException {
    files.requireTicketPath(id, entity);
    // The writer owns the exclusive lock. A cache miss waits for publication or recovery.
    invalidate.accept(id);
    files.prepareIgnoredDirectory(work);
    final Path pending = Files.createDirectory(pending(id));
    return new TicketWrite(files, id, pending, entity, clock);
  }

  /**
   * Only called for private staging, after publication or before a commit has started.
   */
  static void discard(TicketFiles files, Path directory) throws IOException {
    for (final Path entry : files.entries(directory)) {
      if (Files.isDirectory(entry, NOFOLLOW_LINKS)) {
        discard(files, entry);
      } else {
        files.requireFile(entry);
        Files.delete(entry);
      }
    }
    Files.delete(directory);
  }

  public void deleteTicket(TicketId ticket, Runnable onCommit) throws IOException {
    final Path entity = files.activeTickets().resolve(ticket.value());
    files.requireDirectory(entity);
    validateContents(entity);
    try (final TicketWrite write = begin(ticket, entity)) {
      write.delete();
      onCommit.run();
    }
  }

  private void validateContents(Path directory) throws IOException {
    for (final Path entry : files.entries(directory)) {
      if (Files.isDirectory(entry, NOFOLLOW_LINKS)) {
        validateContents(entry);
      } else {
        files.requireFile(entry);
      }
    }
  }

  public void delete(TicketId ticket, Path entity, Set<String> allowed) throws IOException {
    files.requireTicketPath(ticket, entity);
    for (final Path entry : files.entries(entity)) {
      if (!allowed.contains(entry.getFileName().toString())) {
        throw new IOException("Unexpected file in entity selected for deletion: " + entry);
      }
      if (Files.isDirectory(entry, NOFOLLOW_LINKS)) {
        if (!files.entries(entry).isEmpty()) {
          throw new IOException("Entity still has child records: " + entry);
        }
      } else {
        files.requireFile(entry);
      }
    }
    try (final TicketWrite write = begin(ticket, entity)) {
      write.delete();
    }
  }
}
