package org.tubalabs.canai.integration.notification.matrix.session;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Check the runtime and every component before touching a board's private device files. */
final class MatrixDirectory {
  private final RepositoryFiles files;
  private final MatrixProtection protection;
  private final Path directory;

  MatrixDirectory(Path runtime, String board, boolean create) throws IOException {
    MatrixRoute.requireBoard(board);
    files = new RepositoryFiles(runtime);
    for (Path path = runtime; path != null; path = path.getParent()) {
      outsideGit(path);
    }
    protection = new MatrixProtection(runtime);
    final Path notifications = runtime.resolve("notifications");
    protection.checkParent(runtime);
    if (files.directory(notifications)) {
      outsideGit(notifications);
      protection.checkParent(notifications);
    } else if (create) {
      protection.create(notifications);
    }
    final Path matrix = child(notifications.resolve("matrix"), create);
    final Path managed = child(matrix.resolve("managed"), create);
    directory = child(managed.resolve("board-" + board), create);
  }

  private static void outsideGit(Path path) throws IOException {
    if (!Files.notExists(path.resolve(".git"), NOFOLLOW_LINKS)
        || ".git".equalsIgnoreCase(String.valueOf(path.getFileName()))) {
      throw new IOException("Matrix storage must be outside Git.");
    }
  }

  private Path child(Path path, boolean create) throws IOException {
    if (files.directory(path)) {
      outsideGit(path);
      protection.check(path, true);
    } else if (create) {
      protection.create(path);
    }
    return path;
  }

  Path matrixRoot() {
    return directory.getParent().getParent();
  }

  Path deviceState(MatrixSessionDbo row, boolean create) throws IOException {
    return child(session(row.id(), false).resolve("state-" + row.device()), create);
  }

  List<Path> entries() throws IOException {
    return files.entries(directory);
  }

  Path session(UUID id, boolean create) throws IOException {
    final Path path = directory.resolve(id.toString());
    if (create) {
      protection.create(path);
    } else {
      files.requireDirectory(path);
      outsideGit(path);
      protection.check(path, true);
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
