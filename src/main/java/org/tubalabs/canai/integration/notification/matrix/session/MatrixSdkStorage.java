package org.tubalabs.canai.integration.notification.matrix.session;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.FileSystemUtils;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.node.NodeDistribution;
import org.tubalabs.canai.integration.node.NodeProbe;
import org.tubalabs.canai.integration.node.NodeTools;
import org.tubalabs.canai.integration.notification.matrix.MatrixSdkVerifier;

@Component
@RequiredArgsConstructor
public final class MatrixSdkStorage {
  private final CanaiRuntimeDirectory runtime;
  private final MatrixSdkVerifier verifier;
  private final MatrixNodeSelection selection;
  private final NodeProbe probe;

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
    final MatrixStorage storage = new MatrixStorage(runtime.path(), true);
    storage.requireDirectory(storage.root());
    storage.child(storage.root().resolve("sdk"), false);
    return storage;
  }

  public Optional<NodeTools> existing(Path checks) throws IOException {
    final Optional<NodeTools> saved;
    try {
      saved = selection.read(selection.sdk());
    } catch (final IOException damaged) {
      return probe.find(checks);
    }
    if (saved.isPresent() && probe.usable(saved.get(), checks)) {
      return saved;
    }
    return probe.find(checks);
  }

  public MatrixRuntimeCheck publish(Path workspace, Path checks, Optional<NodeTools> existing)
      throws IOException {
    final MatrixStorage storage = checkedStorage();
    final Path root = storage.root();
    final Path candidate = root.resolve("candidate-" + UUID.randomUUID());
    final Path managed = root.resolve("node-" + UUID.randomUUID());
    storage.create(candidate);
    boolean published = false;
    try {
      if (!new MatrixSdkFiles().copy(workspace, candidate)) {
        return MatrixRuntimeCheck.SDK_FILES;
      }
      final NodeTools tools;
      if (existing.isPresent()) {
        tools = existing.get();
      } else {
        storage.create(managed);
        final Optional<NodeTools> installed;
        try {
          installed = NodeDistribution.install(workspace, managed);
        } catch (final IOException failure) {
          return MatrixRuntimeCheck.NODE_EXTRACTION;
        }
        if (installed.isEmpty()) {
          return MatrixRuntimeCheck.NODE_ARCHIVE;
        }
        tools = installed.get();
      }
      if (!probe.usable(tools, checks)) {
        return MatrixRuntimeCheck.NODE_TOOLS;
      }
      selection.save(candidate, tools);
      if (!verifier.loads(candidate)) {
        return MatrixRuntimeCheck.NATIVE_LOAD;
      }
      replace(selection.sdk(), candidate);
      published = true;
      return MatrixRuntimeCheck.READY;
    } finally {
      if (!published) {
        FileSystemUtils.deleteRecursively(candidate);
        FileSystemUtils.deleteRecursively(managed);
      }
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
