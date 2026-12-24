package org.tubalabs.canai.integration.git;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.tubalabs.canai.tools.RepositoryFiles;

/** An atomic rename separates disposable files from any later checkout at the same path. */
record RetiredWorkspace(Path root, RepositoryFiles files) {
  private static final String PREFIX = ".canai-retired-";

  // Active staging is protected from overlapping sweeps. A restart drops only this reservation.
  private static final Set<Path> ACTIVE = ConcurrentHashMap.newKeySet();

  private Path reserve() throws IOException {
    final Path bin = Files.createDirectory(root.resolve(PREFIX + UUID.randomUUID()));
    ACTIVE.add(bin);
    try {
      Files.writeString(bin.resolve("owner"), owner(bin), StandardOpenOption.CREATE_NEW);
      return bin;
    } catch (final IOException | RuntimeException failure) {
      ACTIVE.remove(bin);
      throw failure;
    }
  }

  void move(Path path) throws IOException {
    files.requireDirectory(path);
    final Path bin = reserve();
    try {
      Files.move(path, bin.resolve("tree"), StandardCopyOption.ATOMIC_MOVE);
    } finally {
      ACTIVE.remove(bin);
    }
  }

  Stage stage() throws IOException {
    return new Stage(reserve());
  }

  record Stage(Path bin) implements AutoCloseable {
    Path tree() {
      return bin.resolve("tree");
    }

    @Override
    public void close() throws IOException {
      try {
        dispose(bin);
      } finally {
        ACTIVE.remove(bin);
      }
    }
  }

  private String owner(Path bin) {
    return root.getFileName() + "/" + bin.getFileName();
  }

  void purge() throws IOException {
    for (final Path bin : files.entries(root)) {
      final String name = bin.getFileName().toString();
      if (!name.startsWith(PREFIX) || !name.substring(PREFIX.length())
          .matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
        continue;
      }
      if (ACTIVE.add(bin)) {
        try {
          final Path receipt = bin.resolve("owner");
          if (files.regular(receipt) && files.text(receipt).equals(owner(bin))) {
            dispose(bin);
          }
        } finally {
          ACTIVE.remove(bin);
        }
      }
    }
  }

  private static void dispose(Path bin) throws IOException {
    TemporaryGitDirectory.remove(bin.resolve("tree"));
    Files.delete(bin.resolve("owner"));
    Files.delete(bin);
  }

  // Reject junctions before descending, including inside ignored build output and Git metadata.
  static void inspect(Path root) throws IOException {
    Files.walkFileTree(root, new SimpleFileVisitor<>() {
      @Override
      public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes attrs)
          throws IOException {
        if (attrs.isOther() || !path.equals(path.toRealPath())
            || path.endsWith(".git") && !path.getParent().equals(root)) {
          throw new IOException("Unexpected workspace directory");
        }
        return FileVisitResult.CONTINUE;
      }

      @Override
      public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) throws IOException {
        if (!attrs.isRegularFile() || attrs.isOther() || path.endsWith(".git")) {
          throw new IOException("Unexpected workspace file");
        }
        return FileVisitResult.CONTINUE;
      }
    });
  }
}
