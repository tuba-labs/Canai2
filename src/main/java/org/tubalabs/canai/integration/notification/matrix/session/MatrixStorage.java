package org.tubalabs.canai.integration.notification.matrix.session;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Private storage for Matrix sessions and delivery receipts. */
final class MatrixStorage {
  private final RepositoryFiles files;
  private final MatrixProtection protection;
  private final Path matrix;

  MatrixStorage(Path runtime, boolean create) throws IOException {
    files = new RepositoryFiles(runtime);
    protection = new MatrixProtection(runtime);
    for (Path path = runtime; path != null; path = path.getParent()) {
      outsideGit(path);
    }
    final Path notifications = runtime.resolve("notifications");
    protection.checkParent(runtime);
    if (files.directory(notifications)) {
      outsideGit(notifications);
      protection.checkParent(notifications);
    } else if (create) {
      protection.create(notifications);
    }
    matrix = child(notifications.resolve("matrix"), create);
  }

  Path root() {
    return matrix;
  }

  void create(Path directory) throws IOException {
    protection.create(directory);
  }

  void requireDirectory(Path path) throws IOException {
    files.requireDirectory(path);
    outsideGit(path);
    protection.check(path, true);
  }

  List<Path> entries(Path directory) throws IOException {
    return files.entries(directory);
  }

  private static void outsideGit(Path path) throws IOException {
    if (!Files.notExists(path.resolve(".git"), NOFOLLOW_LINKS)
        || ".git".equalsIgnoreCase(String.valueOf(path.getFileName()))) {
      throw new IOException("Matrix storage must be outside Git.");
    }
  }

  Path child(Path path, boolean create) throws IOException {
    if (files.directory(path)) {
      outsideGit(path);
      protection.check(path, true);
    } else if (create) {
      protection.create(path);
    }
    return path;
  }

  void checkFile(Path path) throws IOException {
    files.requireFile(path);
    protection.check(path, false);
  }

  List<Path> checkedTree(Path root) throws IOException {
    final List<Path> paths = new ArrayList<>();
    for (final Path path : files.entries(root)) {
      if (Files.isDirectory(path, NOFOLLOW_LINKS)) {
        child(path, false);
        paths.addAll(checkedTree(path));
      } else {
        checkFile(path);
        paths.add(path);
      }
    }
    paths.add(root);
    return paths;
  }
}
