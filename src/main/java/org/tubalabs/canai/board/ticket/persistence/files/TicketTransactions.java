package org.tubalabs.canai.board.ticket.persistence.files;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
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
  private final TicketPublications publications = new TicketPublications();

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
    return new TicketWrite(files, id, pending, entity, clock, published, publications);
  }

  /**
   * Called under the catalog monitor. Allow commits between reads, then revisit changed paths
   * and decide under one stable publication. Neither callback may wait for a ticket lock.
   */
  public <T> void reviewCategories(IoSupplier<List<Path>> directories, Function<Path, T> read,
      CategoryDecision<T> decision) throws IOException {
    publications.review(() -> {
      checkPlans();
      return directories.get();
    }, read, decision);
  }

  @FunctionalInterface
  public interface CategoryDecision<T> {
    void apply(List<T> usage) throws IOException;
  }

  private void checkPlans() throws IOException {
    checkPlans(work);
    checkPlans(privateWork());
  }

  private void checkPlans(Path root) throws IOException {
    for (final Path journal : files.entries(root)) {
      if (!journal.getFileName().toString().equals(".gitignore")
          && files.occupied(journal.resolve("plan.yml"))
          && !files.regular(journal.resolve("committed"))) {
        throw new IOException("Recover the interrupted ticket write before reviewing categories.");
      }
    }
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

  public TicketWrite beginAcceptance(TicketId id) throws IOException {
    final Path directory = files.privateTickets().resolve(id.value());
    files.requireDirectory(directory);
    validateContents(directory);
    return begin(id, directory);
  }

  /** Both ticket locks are held. A single rename transfers the log and every payload version. */
  public void moveTo(TicketId id, TicketTransactions target) throws IOException {
    beforeWrite.accept(id);
    target.beforeWrite.accept(id);
    final Path source = files.activeTickets().resolve(id.value());
    final Path destination = target.files.activeTickets().resolve(id.value());
    new TicketTransfer(files, source).verify();
    target.files.createDirectories(destination.getParent());
    publications.publish(id, () -> {
      target.publications.publish(id, () -> {
        if (target.files.occupied(destination)) {
          throw new FileAlreadyExistsException(destination.toString());
        }
        // Never fall back to a recursive copy and deletion across file systems.
        Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE);
        files.events.forget(source);
        target.files.events.forget(destination);
        return null;
      });
      return null;
    });
    published.accept(id, Optional.empty());
    target.published.accept(id, Optional.of(destination));
  }

  public void clearRuns(TicketId id) throws IOException {
    final Path runs = files.local().resolve("runs").resolve(id.value());
    if (files.directory(runs)) {
      discard(files, runs);
    }
  }

  private void validateContents(Path directory) throws IOException {
    for (final Path entry : files.entries(directory)) {
      if (files.directory(entry)) {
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
      if (files.directory(entry)) {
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
