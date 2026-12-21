package org.tubalabs.canai.board.ticket.persistence.files;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Resolves ticket locations inside a checkout. */
public class TicketFiles extends RepositoryFiles {
  protected TicketFiles(TicketFiles source) {
    super(source);
  }

  public <T> T record(Path file, Class<T> type, IoSupplier<T> reader) throws IOException {
    return reader.get();
  }

  public TicketFiles(Path checkout) throws IOException {
    super(checkout);
  }

  public static TicketId ticketId(Path ticketDirectory) {
    return new TicketId(ticketDirectory.getFileName().toString());
  }

  public Path root() {
    return checkout.resolve(CanaiDirectory.NAME);
  }

  /** Registration-private storage. Never inside either Git checkout. */
  public Path local() {
    return checkout.resolveSibling("." + checkout.getFileName() + "-yolo");
  }

  @Override
  protected Path storageRoot(Path path) {
    return path.startsWith(local()) ? local() : checkout;
  }

  public Path privateTickets() {
    return local().resolve("tickets");
  }

  public Path acceptance(TicketId id) {
    return local().resolve("accepted").resolve(id.value());
  }

  public Path activeTickets() {
    return root().resolve("tickets");
  }

  public Path archivedTickets() {
    return root().resolve("tickets_done");
  }

  Path requireTicketPath(TicketId id, Path path) throws IOException {
    if (!path.equals(path.normalize())) {
      throw new IOException("Unnormalized ticket path: " + path);
    }
    if (path.startsWith(privateTickets().resolve(id.value()))) {
      return privateTickets().resolve(id.value());
    }
    if (path.startsWith(activeTickets().resolve(id.value()))) {
      return activeTickets().resolve(id.value());
    }
    if (path.startsWith(archivedTickets())) {
      final Path relative = archivedTickets().relativize(path);
      if (relative.getNameCount() >= 2 && relative.getName(1).toString().equals(id.value())
          && relative.getName(0).toString().matches("[0-9]{4}-(0[1-9]|1[0-2])")) {
        return archivedTickets().resolve(relative.subpath(0, 2));
      }
    }
    throw new IOException("Path does not belong to ticket " + id + ": " + path);
  }

  /**
   * Called under the ticket lock. Never replace an occupied destination.
   */
  public static void move(Path source, Path target) throws IOException {
    if (!Files.notExists(target, NOFOLLOW_LINKS)) {
      throw new FileAlreadyExistsException(target.toString());
    }
    try {
      Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
    } catch (final AtomicMoveNotSupportedException e) {
      Files.move(source, target);
    }
  }
}
