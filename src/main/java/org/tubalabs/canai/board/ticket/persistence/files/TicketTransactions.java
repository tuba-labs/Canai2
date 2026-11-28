package org.tubalabs.canai.board.ticket.persistence.files;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;
import org.tubalabs.canai.board.ticket.TicketId;

/**
 * A per-ticket workspace on the same filesystem as both active and archived records.
 */
public final class TicketTransactions {
  private final TicketFiles files;
  private final Path work;

  public TicketTransactions(TicketFiles files) {
    this.files = files;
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
    prepareWork();
    final Path pending = Files.createDirectory(pending(id));
    return new TicketWrite(files, id, pending, entity);
  }

  private void prepareWork() throws IOException {
    final Path ignore = work.resolve(".gitignore");
    if (files.regular(ignore) && files.text(ignore).equals("*\n")) {
      return;
    }
    initializeWork(ignore);
  }

  private synchronized void initializeWork(Path ignore) throws IOException {
    files.createDirectories(work);
    try {
      Files.writeString(ignore, "*\n", StandardOpenOption.CREATE_NEW);
    } catch (final FileAlreadyExistsException e) {
      if (!files.text(ignore).equals("*\n")) {
        throw new IOException("Unexpected ticket staging ignore rules in " + ignore, e);
      }
    }
  }

  /**
   * Only called for private staging, after publication or before a commit has started.
   */
  static void discard(TicketFiles files, Path directory) throws IOException {
    for (final Path entry : files.entries(directory)) {
      if (Files.isDirectory(entry, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
        discard(files, entry);
      } else {
        files.requireFile(entry);
        Files.delete(entry);
      }
    }
    Files.delete(directory);
  }

  public void delete(TicketId ticket, Path entity, Set<String> allowed) throws IOException {
    files.requireTicketPath(ticket, entity);
    for (final Path entry : files.entries(entity)) {
      if (!allowed.contains(entry.getFileName().toString())) {
        throw new IOException("Unexpected file in entity selected for deletion: " + entry);
      }
      if (Files.isDirectory(entry, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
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
