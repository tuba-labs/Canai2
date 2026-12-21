package org.tubalabs.canai.app.notification.settings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;
import org.tubalabs.canai.tools.RepositoryFiles;

@Repository
@RequiredArgsConstructor
final class DestinationRepository {
  private final CanaiRuntimeDirectory runtime;
  private final YamlSettingsStore yaml;

  private Path directory(String board) {
    final Path root = runtime.path().resolve("notifications/destinations");
    if (board.isEmpty()) {
      return root.resolve("app");
    }
    if (!board.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")) {
      throw new IllegalArgumentException("Invalid board.");
    }
    return root.resolve("boards").resolve(board);
  }

  void load(String board, Map<UUID, DestinationDbo> rows) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(runtime.path());
    for (final Path path : files.entries(directory(board))) {
      if (path.getFileName().toString().endsWith(".yml")) {
        final DestinationDbo row = yaml.load(path, DestinationDbo.class).orElseThrow();
        final UUID id = row.destination().id();
        if (!board.equals(row.board()) || !path.equals(directory(board).resolve(id + ".yml"))) {
          throw new IOException("Destination identity mismatch.");
        }
        rows.put(id, row);
      }
    }
  }

  void save(DestinationDbo row) throws IOException {
    final Path directory = directory(row.board());
    new RepositoryFiles(runtime.path()).createDirectories(directory);
    yaml.save(directory.resolve(row.destination().id() + ".yml"), row);
  }

  Map<UUID, MatrixShareDbo> shares(String board, Collection<DestinationDbo> rows)
      throws IOException {
    final Map<UUID, MatrixShareDbo> shares = new HashMap<>();
    if (board.isEmpty()) {
      return shares;
    }
    final RepositoryFiles files = new RepositoryFiles(runtime.path());
    final Path directory = directory(board).resolve("matrix-shares");
    for (final DestinationDbo row : rows) {
      if (board.equals(row.board()) && MatrixAddress.PROVIDER.equals(row.destination().provider())
          && row.access().address().isEmpty()) {
        final UUID id = row.destination().id();
        final Path file = directory.resolve(id + ".yml");
        if (files.regular(file)) {
          yaml.load(file, MatrixShareDbo.class).filter(share -> share.appliesTo(row))
              .ifPresent(share -> shares.put(id, share));
        }
      }
    }
    return shares;
  }

  void remove(String board, UUID id) throws IOException {
    Files.delete(directory(board).resolve(id + ".yml"));
  }
}
