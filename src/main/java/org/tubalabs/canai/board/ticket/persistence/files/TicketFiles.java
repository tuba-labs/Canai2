package org.tubalabs.canai.board.ticket.persistence.files;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Resolves ticket locations in the board, private work area and local logs checkout. */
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

  /** Registration-private work and dependency receipts, outside Git. */
  public Path local() {
    return CanaiDirectory.privateTicketsRoot(checkout);
  }

  public Path logs() {
    return CanaiDirectory.ticketLogs(checkout);
  }

  public Path maintenanceArchive() {
    return logs().resolve(CanaiDirectory.NAME).resolve("tickets_done");
  }

  public List<Path> archives() {
    return List.of(archivedTickets(), maintenanceArchive());
  }

  public Path yoloArchive(TicketId id) {
    return logs().resolve(CanaiDirectory.NAME).resolve("yolo_done").resolve(id.value());
  }

  @Override
  protected Path storageRoot(Path path) {
    if (path.startsWith(logs())) {
      return logs();
    }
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
    if (path.startsWith(yoloArchive(id))) {
      return yoloArchive(id);
    }
    for (final Path archive : archives()) {
      if (!path.startsWith(archive)) {
        continue;
      }
      final Path relative = archive.relativize(path);
      if (relative.getNameCount() >= 2 && relative.getName(1).toString().equals(id.value())
          && relative.getName(0).toString().matches("[0-9]{4}-(0[1-9]|1[0-2])")) {
        return archive.resolve(relative.subpath(0, 2));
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
