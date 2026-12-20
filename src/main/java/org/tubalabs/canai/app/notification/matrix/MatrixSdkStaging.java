package org.tubalabs.canai.app.notification.matrix;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;

/** Run logs stay beside the command workspace. Never follow a staged link during cleanup. */
record MatrixSdkStaging(Path directory) implements AutoCloseable {
  Path createWorkspace() throws IOException {
    return Files.createDirectory(directory.resolve("workspace"));
  }

  @Override
  public void close() throws IOException {
    Files.walkFileTree(directory, new SimpleFileVisitor<>() {
      @Override
      public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes attributes)
          throws IOException {
        // On Windows a junction can be both a directory and a reparse point.
        if (attributes.isOther() || !path.equals(path.toRealPath())) {
          throw new IOException("Redirected SDK staging directory.");
        }
        return FileVisitResult.CONTINUE;
      }

      @Override
      public FileVisitResult visitFile(Path path, BasicFileAttributes attributes) throws IOException {
        Files.delete(path);
        return FileVisitResult.CONTINUE;
      }

      @Override
      public FileVisitResult postVisitDirectory(Path path, IOException failure) throws IOException {
        if (failure != null) {
          throw failure;
        }
        Files.delete(path);
        return FileVisitResult.CONTINUE;
      }
    });
  }
}
