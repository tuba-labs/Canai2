package org.tubalabs.canai.tools;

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
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** Files under a known directory. Rejects traversal, symbolic links and redirected paths. */
public class RepositoryFiles {
  private static final Object STAGING_INITIALIZATION = new Object();
  protected final Path checkout;

  /** Reuse an already validated checkout for an in-memory view. */
  protected RepositoryFiles(RepositoryFiles source) {
    checkout = source.checkout;
  }

  public RepositoryFiles(Path checkout) throws IOException {
    this.checkout = checkout.toAbsolutePath().normalize();
    requireDirectory(this.checkout);
  }

  public String checkoutRelative(Path file) throws IOException {
    requireFile(file);
    return checkout.relativize(file).toString().replace('\\', '/');
  }

  protected Path storageRoot(Path path) {
    return checkout;
  }

  private Optional<BasicFileAttributes> attributes(Path path) throws IOException {
    final Path root = storageRoot(path);
    if (!path.startsWith(root) || !path.equals(path.normalize())) {
      throw new IOException("Path outside repository storage: " + path);
    }
    // Reject links at each component. Resolve the root before descending and the deepest
    // existing path once, instead of re-resolving every prefix for each ancestor.
    Path current = root;
    while (true) {
      final BasicFileAttributes attrs;
      try {
        attrs = Files.readAttributes(current, BasicFileAttributes.class, NOFOLLOW_LINKS);
      } catch (final NoSuchFileException e) {
        if (!current.equals(root) && !current.getParent().equals(root)) {
          requireRealPath(current.getParent());
        }
        return Optional.empty();
      }
      if (attrs.isSymbolicLink() || attrs.isOther()) {
        throw redirected(current);
      }
      if (current.equals(root) || current.equals(path)) {
        requireRealPath(current);
      }
      if (current.equals(path)) {
        return Optional.of(attrs);
      }
      if (!attrs.isDirectory()) {
        throw new IOException("Expected a directory at " + current);
      }
      current = current.resolve(path.getName(current.getNameCount()));
    }
  }

  private static void requireRealPath(Path path) throws IOException {
    if (!path.equals(path.toRealPath())) {
      throw redirected(path);
    }
  }

  private static IOException redirected(Path path) {
    return new IOException("Links and redirected paths are not repository storage: " + path);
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

  public void writeText(Path file, String text) throws IOException {
    regular(file);
    final Path work = file.resolveSibling(".tmp");
    prepareIgnoredDirectory(work);
    final Path temporary = Files.createTempFile(work, "write-", ".tmp");
    try {
      Files.writeString(temporary, text, UTF_8);
      try {
        if (regular(file) && Files.mismatch(temporary, file) == -1) {
          return;
        }
      } catch (final NoSuchFileException removed) {
        // A concurrent reset removed the previous override. Publish the submitted version.
      }
      try {
        Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING);
      } catch (final AtomicMoveNotSupportedException e) {
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
      }
    } finally {
      Files.deleteIfExists(temporary);
    }
  }

  public void prepareIgnoredDirectory(Path directory) throws IOException {
    final Path ignore = directory.resolve(".gitignore");
    if (regular(ignore) && text(ignore).equals("*\n")) {
      return;
    }
    synchronized (STAGING_INITIALIZATION) {
      createDirectories(directory);
      try {
        Files.writeString(ignore, "*\n", StandardOpenOption.CREATE_NEW);
      } catch (final FileAlreadyExistsException e) {
        if (!text(ignore).equals("*\n")) {
          throw new IOException("Unexpected staging ignore rules in " + ignore, e);
        }
      }
    }
  }
}
