package org.tubalabs.canai.integration.notification.matrix.session;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.FileSystemUtils;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.notification.matrix.MatrixSdkVerifier;

@Component
@RequiredArgsConstructor
public final class MatrixSdkStorage {
  private final CanaiRuntimeDirectory runtime;
  private final MatrixSdkVerifier verifier;

  public Path prepare() throws IOException {
    checkedStorage();
    final Path temp = Path.of(System.getProperty("java.io.tmpdir")).toRealPath();
    if (temp.startsWith(runtime.path())) {
      throw new IOException("SDK staging requires a separate temporary directory.");
    }
    for (Path path = temp; path != null; path = path.getParent()) {
      MatrixStorage.outsideGit(path);
    }
    final Path directory = temp.resolve("matrix-sdk-" + UUID.randomUUID());
    new MatrixProtection(temp).create(directory);
    return directory;
  }

  private MatrixStorage checkedStorage() throws IOException {
    final MatrixStorage storage = new MatrixStorage(runtime.path(), false);
    storage.requireDirectory(storage.root());
    storage.child(storage.root().resolve("sdk"), false);
    return storage;
  }

  public boolean publish(Path workspace) throws IOException {
    final MatrixStorage storage = checkedStorage();
    final Path root = storage.root();
    final Path candidate = root.resolve("candidate-" + UUID.randomUUID());
    storage.create(candidate);
    try {
      if (!new MatrixSdkFiles().copy(workspace, candidate) || !verifier.loads(candidate)) {
        return false;
      }
      replace(root.resolve("sdk"), candidate);
      return true;
    } finally {
      FileSystemUtils.deleteRecursively(candidate);
    }
  }

  private static void replace(Path target, Path candidate) throws IOException {
    if (Files.notExists(target, NOFOLLOW_LINKS)) {
      Files.move(candidate, target, ATOMIC_MOVE);
      return;
    }
    final Path previous = target.resolveSibling("previous-sdk-" + UUID.randomUUID());
    Files.move(target, previous, ATOMIC_MOVE);
    try {
      Files.move(candidate, target, ATOMIC_MOVE);
    } catch (final IOException failure) {
      Files.move(previous, target, ATOMIC_MOVE);
      throw failure;
    }
  }
}
