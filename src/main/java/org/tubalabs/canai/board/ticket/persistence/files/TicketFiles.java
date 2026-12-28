package org.tubalabs.canai.board.ticket.persistence.files;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Resolves ticket locations in the board, private work area and local logs checkout. */
public class TicketFiles extends RepositoryFiles {
  final TicketEvents events;
  private TicketProjection pinned;

  protected TicketFiles(TicketFiles source) {
    super(source);
    events = source.events;
  }

  public <T> T record(Path file, Class<T> type, IoSupplier<T> reader) throws IOException {
    return reader.get();
  }

  public TicketFiles(Path checkout) throws IOException {
    super(checkout);
    events = new TicketEvents(this);
  }

  public TicketFiles snapshot(Path directory, boolean reload) throws IOException {
    if (reload) {
      events.forget(directory);
    }
    final TicketFiles view = new TicketFiles(this);
    view.pinned = events.load(directory);
    return view;
  }

  public TicketChange snapshotChange() {
    return pinned.state().lastChange();
  }

  /** Includes edits to children that leave the core ticket version unchanged. */
  public long sequence(Path directory) throws IOException {
    return events.load(directory).state().sequence();
  }

  public Optional<TicketNotice> snapshotNotice() {
    return pinned.state().notice();
  }

  public void clearEvents() {
    events.clear();
  }

  private TicketProjection projection(Path path) throws IOException {
    if (pinned != null) {
      return pinned;
    }
    final Path root = events.root(path);
    if (root == null || path.equals(root)) {
      return null;
    }
    final Path first = root.resolve(path.getName(root.getNameCount()));
    if (Files.exists(first, NOFOLLOW_LINKS)) {
      events.disk.requireDirectory(first);
    }
    return events.load(root);
  }

  @Override
  public boolean directory(Path path) throws IOException {
    // RepositoryFiles validates the checkout during construction.
    final TicketProjection view = events == null ? null : projection(path);
    return view == null ? super.directory(path) : view.directories().containsKey(path);
  }

  @Override
  public List<Path> entries(Path path) throws IOException {
    if (pinned != null) {
      return pinned.directories().getOrDefault(path, List.of());
    }
    final Path root = events.root(path);
    if (root == null) {
      return super.entries(path);
    }
    final TicketProjection view = path.equals(root) ? events.load(root) : projection(path);
    return view.directories().getOrDefault(path, List.of());
  }

  @Override
  public boolean regular(Path path) throws IOException {
    final TicketProjection view = projection(path);
    return view == null ? super.regular(path) : view.regular(path);
  }

  @Override
  public boolean occupied(Path path) throws IOException {
    final TicketProjection view = projection(path);
    return view == null ? super.occupied(path)
        : view.regular(path) || view.directories().containsKey(path);
  }

  @Override
  public BasicFileAttributes fileAttributes(Path path) throws IOException {
    final TicketProjection view = projection(path);
    return view == null ? super.fileAttributes(path) : view.attributes(path, events.disk);
  }

  @Override
  public String text(Path path) throws IOException {
    final TicketProjection view = projection(path);
    if (view != null) {
      final String text = view.state().text().get(view.key(path));
      if (text != null) {
        return text;
      }
    }
    return super.text(path);
  }

  @Override
  public InputStream input(Path path) throws IOException {
    final TicketProjection view = projection(path);
    if (view == null) {
      return super.input(path);
    }
    final String text = view.state().text().get(view.key(path));
    return text == null ? events.disk.input(view.binary(path))
        : new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
  }

  @Override
  public String checkoutRelative(Path file) throws IOException {
    final TicketProjection view = projection(file);
    return view == null ? super.checkoutRelative(file)
        : events.disk.checkoutRelative(view.binary(file));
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
    return yoloArchiveRoot().resolve(id.value());
  }

  public Path yoloArchiveRoot() {
    return logs().resolve(CanaiDirectory.NAME).resolve("yolo_done");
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
