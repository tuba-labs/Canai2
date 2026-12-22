package org.tubalabs.canai.board.ticket.persistence.files;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.tubalabs.canai.board.ticket.TicketId;

/**
 * A per-ticket workspace on the same filesystem as both active and archived records.
 */
public final class TicketTransactions {
  private final Consumer<TicketId> beforeWrite;
  private final TicketFiles files;
  private final Clock clock;
  private final Path work;
  private final BiConsumer<TicketId, Optional<Path>> published;

  public TicketTransactions(TicketFiles files) {
    this(files, Clock.systemUTC());
  }

  public TicketTransactions(TicketFiles files, Clock clock) {
    this(files, clock, (id, path) -> {});
  }

  public TicketTransactions(TicketFiles files, Clock clock,
      BiConsumer<TicketId, Optional<Path>> published) {
    this(files, clock, published, ignored -> {});
  }

  public TicketTransactions(TicketFiles files, Clock clock,
      BiConsumer<TicketId, Optional<Path>> published, Consumer<TicketId> beforeWrite) {
    this.beforeWrite = beforeWrite;
    this.files = files;
    this.clock = clock;
    this.published = published;
    work = files.root().resolve(".ticket-work");
  }

  public Path pending(TicketId id) {
    return work.resolve(id.value());
  }

  public Path privateWork() {
    return files.local().resolve(".ticket-work");
  }

  public boolean unfinished(TicketId id) throws IOException {
    return files.occupied(pending(id)) || files.occupied(privateWork().resolve(id.value()));
  }

  public Path directory() {
    return work;
  }

  public TicketWrite begin(TicketId id, Path entity) throws IOException {
    beforeWrite.accept(id);
    return beginArchive(id, entity);
  }

  public TicketWrite beginArchive(TicketId id, Path entity) throws IOException {
    files.requireTicketPath(id, entity);
    final Path staging = entity.startsWith(files.privateTickets()) ? privateWork() : work;
    files.prepareIgnoredDirectory(staging);
    final Path pending = Files.createDirectory(staging.resolve(id.value()));
    return new TicketWrite(files, id, pending, entity, clock, published);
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
    deleteTicket(ticket, files.activeTickets().resolve(ticket.value()), onCommit);
  }

  public void deleteTicket(TicketId ticket, Path entity, Runnable onCommit) throws IOException {
    if (!files.requireTicketPath(ticket, entity).equals(entity)) {
      throw new IOException("Expected a ticket directory.");
    }
    files.requireDirectory(entity);
    validateContents(entity);
    try (final TicketWrite write = begin(ticket, entity)) {
      write.delete();
      onCommit.run();
    }
  }

  /** Only ID links survive acceptance, so transitive prerequisites remain verifiable. */
  public void accept(TicketId id, List<TicketId> parents) throws IOException {
    final Path directory = files.privateTickets().resolve(id.value());
    files.requireDirectory(directory);
    validateContents(directory);
    clearRuns(id);
    try (final TicketWrite write = begin(id, directory)) {
      write.accept(parents);
    }
  }

  public void clearRuns(TicketId id) throws IOException {
    final Path runs = files.local().resolve("runs").resolve(id.value());
    if (files.directory(runs)) {
      discard(files, runs);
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
