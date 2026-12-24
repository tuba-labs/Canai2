package org.tubalabs.canai.board.knowledge.usage;

import static org.tubalabs.canai.board.knowledge.usage.UsageFiles.JSON;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.tubalabs.canai.tools.RepositoryFiles;

/** The original entry/version/history/exchange layout remains readable during recovery. */
record LegacyObservations(RepositoryFiles files, Path root) {
  List<ObservationDbo> all() throws IOException {
    final List<ObservationDbo> rows = new ArrayList<>();
    for (final Path entry : files.entries(root)) {
      if (entry.getFileName().toString().length() == 36) {
        for (final Path version : files.entries(entry)) {
          rows.addAll(read(version));
        }
      }
    }
    return rows;
  }

  List<ObservationDbo> read(Path directory) throws IOException {
    final List<ObservationDbo> rows = new ArrayList<>();
    for (final Path path : files.entries(directory.resolve("history"))) {
      if (path.getFileName().toString().endsWith(".json")) {
        final ObservationDbo row = JSON.readValue(files.text(path), ObservationDbo.class);
        if (!path(row).equals(path)) {
          throw new IOException("Inconsistent knowledge observation at " + path);
        }
        rows.add(row);
      }
    }
    return rows;
  }

  void remove(ObservationDbo row) throws IOException {
    final Path path = path(row);
    if (!row.equals(JSON.readValue(files.text(path), ObservationDbo.class))) {
      throw new IOException("Legacy observation changed during migration at " + path);
    }
    Files.delete(path);
  }

  private Path path(ObservationDbo row) {
    return root.resolve(row.entry().toString()).resolve(row.version().toString())
        .resolve("history").resolve(row.exchange() + ".json");
  }
}
