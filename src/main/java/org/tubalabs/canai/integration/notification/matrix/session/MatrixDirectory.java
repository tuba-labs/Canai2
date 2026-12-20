package org.tubalabs.canai.integration.notification.matrix.session;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

final class MatrixDirectory {
  private final MatrixStorage storage;
  private final Path directory;

  MatrixDirectory(Path runtime, String board, boolean create) throws IOException {
    MatrixRoute.requireBoard(board);
    storage = new MatrixStorage(runtime, create);
    final Path managed = storage.child(storage.root().resolve("managed"), create);
    directory = storage.child(managed.resolve("board-" + board), create);
  }

  Path matrixRoot() {
    return storage.root();
  }

  Path deviceState(MatrixSessionDbo row, boolean create) throws IOException {
    return storage.child(session(row.id(), false).resolve("state-" + row.device()), create);
  }

  List<Path> entries() throws IOException {
    return storage.entries(directory);
  }

  Path session(UUID id, boolean create) throws IOException {
    final Path path = directory.resolve(id.toString());
    if (create) {
      storage.create(path);
    } else {
      storage.requireDirectory(path);
    }
    return path;
  }

  void checkFile(Path path) throws IOException {
    storage.checkFile(path);
  }

  List<Path> checkedTree(Path root) throws IOException {
    return storage.checkedTree(root);
  }
}
