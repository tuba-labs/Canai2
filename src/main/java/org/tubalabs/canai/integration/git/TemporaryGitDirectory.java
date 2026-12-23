package org.tubalabs.canai.integration.git;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributeView;
import lombok.Getter;
import lombok.experimental.Accessors;

/** Owns one unpublished checkout. Moving it into place ends the need for cleanup. */
@Getter
@Accessors(fluent = true)
public final class TemporaryGitDirectory implements AutoCloseable {
  private final Path path;

  public TemporaryGitDirectory(Path parent, String prefix) throws IOException {
    path = Files.createTempDirectory(parent, prefix);
  }

  @Override
  public void close() throws IOException {
    remove(path);
  }

  static void remove(Path path) throws IOException {
    if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
      Files.walkFileTree(path, new Cleanup());
    }
  }

  private static final class Cleanup extends SimpleFileVisitor<Path> {
    @Override
    public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
        throws IOException {
      if (attributes.isOther() || !directory.toAbsolutePath().normalize()
          .equals(directory.toRealPath())) {
        throw new IOException("Refusing to remove a redirected Git directory");
      }
      return FileVisitResult.CONTINUE;
    }

    @Override
    public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
      try {
        Files.delete(file);
      } catch (final AccessDeniedException e) {
        // Git for Windows marks even unfinished pack files read-only.
        final DosFileAttributeView dos = Files.getFileAttributeView(
            file, DosFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile() || dos == null || !dos.readAttributes().isReadOnly()) {
          throw e;
        }
        dos.setReadOnly(false);
        Files.delete(file);
      }
      return FileVisitResult.CONTINUE;
    }

    @Override
    public FileVisitResult postVisitDirectory(Path directory, IOException failure)
        throws IOException {
      if (failure != null) {
        throw failure;
      }
      Files.delete(directory);
      return FileVisitResult.CONTINUE;
    }
  }
}
