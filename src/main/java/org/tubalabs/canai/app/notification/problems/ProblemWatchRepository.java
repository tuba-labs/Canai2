package org.tubalabs.canai.app.notification.problems;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.tools.RepositoryFiles;

@Repository
@RequiredArgsConstructor
final class ProblemWatchRepository {
  private final CanaiRuntimeDirectory runtime;
  private final YamlSettingsStore yaml;

  private Path directory(UUID watch) throws IOException {
    final Path directory = runtime.path().resolve("notifications/problems")
        .resolve(watch.toString());
    new RepositoryFiles(runtime.path()).createDirectories(directory);
    return directory;
  }

  Optional<ProblemWatchDbo> find(ProblemWatchDbo watch) throws IOException {
    return yaml.load(directory(watch.id()).resolve("watch.yml"), ProblemWatchDbo.class)
        .filter(row -> row.id().equals(watch.id()) && row.board().equals(watch.board())
            && row.destination().equals(watch.destination())
            && row.subscription().equals(watch.subscription()));
  }

  void save(ProblemWatchDbo watch) throws IOException {
    yaml.save(directory(watch.id()).resolve("watch.yml"), watch);
  }

  void reset(String board, UUID destination) throws IOException {
    Files.deleteIfExists(directory(ProblemWatchDbo.key(board, destination)).resolve("watch.yml"));
  }

  Map<UUID, ProblemOccurrenceDbo> active(UUID watch) throws IOException {
    final Map<UUID, ProblemOccurrenceDbo> result = new HashMap<>();
    final Path directory = directory(watch);
    for (final Path file : new RepositoryFiles(runtime.path()).entries(directory)) {
      if (file.toString().endsWith(".yml") && !file.equals(directory.resolve("watch.yml"))) {
        final ProblemOccurrenceDbo row = yaml.load(file, ProblemOccurrenceDbo.class).orElseThrow();
        if (!watch.equals(row.watch())
            || !file.equals(directory.resolve(row.fingerprint() + ".yml"))) {
          throw new IOException("Invalid board problem identity.");
        }
        result.put(row.fingerprint(), row);
      }
    }
    return result;
  }

  void save(ProblemOccurrenceDbo row) throws IOException {
    yaml.save(directory(row.watch()).resolve(row.fingerprint() + ".yml"), row);
  }

  void resolve(ProblemOccurrenceDbo row) throws IOException {
    Files.delete(directory(row.watch()).resolve(row.fingerprint() + ".yml"));
  }
}
