package org.tubalabs.canai.board.ticket.persistence.files;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.tools.CanaiDirectory;

/**
 * All paths originate from the checkout and validated single path components.
 */
public final class TicketFiles {
  private final Path checkout;

  public TicketFiles(Path checkout) throws IOException {
    this.checkout = checkout.toAbsolutePath().normalize();
    requireDirectory(this.checkout);
  }

  public Path root() {
    return checkout.resolve(CanaiDirectory.NAME);
  }

  public Path activeTickets() {
    return root().resolve("tickets");
  }

  public Path archivedTickets() {
    return root().resolve("tickets_done");
  }

  void requireTicketPath(TicketId id, Path path) throws IOException {
    if (!path.equals(path.normalize())) {
      throw new IOException("Unnormalized ticket path: " + path);
    }
    if (path.startsWith(activeTickets().resolve(id.value()))) {
      return;
    }
    if (path.startsWith(archivedTickets())) {
      final Path relative = archivedTickets().relativize(path);
      if (relative.getNameCount() >= 2 && relative.getName(1).toString().equals(id.value())
          && relative.getName(0).toString().matches("[0-9]{4}-(0[1-9]|1[0-2])")) {
        return;
      }
    }
    throw new IOException("Path does not belong to ticket " + id + ": " + path);
  }

  private Optional<BasicFileAttributes> attributes(Path path) throws IOException {
    if (!path.startsWith(checkout) || !path.equals(path.normalize())) {
      throw new IOException("Path outside ticket storage: " + path);
    }
    if (!path.equals(checkout) && !directory(path.getParent())) {
      return Optional.empty();
    }
    try {
      final BasicFileAttributes attrs =
          Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS);
      if (attrs.isSymbolicLink() || attrs.isOther() || !path.equals(path.toRealPath())) {
        throw new IOException("Links and redirected paths are not ticket storage: " + path);
      }
      return Optional.of(attrs);
    } catch (final NoSuchFileException e) {
      return Optional.empty();
    }
  }

  public boolean directory(Path path) throws IOException {
    final Optional<BasicFileAttributes> attrs = attributes(path);
    if (attrs.isPresent() && !attrs.get().isDirectory()) {
      throw new IOException("Expected a directory at " + path);
    }
    return attrs.isPresent();
  }

  /**
   * Even an unusable on-disk entry reserves its ID. Do not follow it to test occupancy.
   */
  public boolean occupied(Path path) throws IOException {
    if (!directory(path.getParent())) {
      return false;
    }
    try {
      Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS);
      return true;
    } catch (final NoSuchFileException e) {
      return false;
    }
  }

  public void requireDirectory(Path path) throws IOException {
    if (!directory(path)) {
      throw new NoSuchFileException(path.toString());
    }
  }

  public boolean regular(Path path) throws IOException {
    final Optional<BasicFileAttributes> attrs = attributes(path);
    if (attrs.isPresent() && !attrs.get().isRegularFile()) {
      throw new IOException("Expected a regular file at " + path);
    }
    return attrs.isPresent();
  }

  public void requireFile(Path path) throws IOException {
    fileAttributes(path);
  }

  public BasicFileAttributes fileAttributes(Path path) throws IOException {
    final BasicFileAttributes attrs = attributes(path)
        .orElseThrow(() -> new NoSuchFileException(path.toString()));
    if (!attrs.isRegularFile()) {
      throw new IOException("Expected a regular file at " + path);
    }
    return attrs;
  }

  public void createDirectories(Path path) throws IOException {
    if (!directory(path)) {
      Files.createDirectories(path);
      requireDirectory(path);
    }
  }

  public List<Path> entries(Path path) throws IOException {
    if (!directory(path)) {
      return List.of();
    }
    try (final Stream<Path> entries = Files.list(path)) {
      return entries.sorted().toList();
    } catch (final UncheckedIOException e) {
      throw e.getCause();
    }
  }

  public InputStream input(Path path) throws IOException {
    requireFile(path);
    return Files.newInputStream(path, NOFOLLOW_LINKS);
  }

  public String text(Path path) throws IOException {
    try (final InputStream input = input(path)) {
      return UTF_8.newDecoder().decode(ByteBuffer.wrap(input.readAllBytes())).toString();
    }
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
