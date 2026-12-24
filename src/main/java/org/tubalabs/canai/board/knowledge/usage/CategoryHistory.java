package org.tubalabs.canai.board.knowledge.usage;

import static org.tubalabs.canai.board.knowledge.usage.UsageFiles.JSON;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.tubalabs.canai.tools.BoardFileSize;
import org.tubalabs.canai.tools.RepositoryFiles;

/** One-based, contiguous parts. Only the tail grows. Older parts can finish pending rows. */
record CategoryHistory(RepositoryFiles files, Path directory, long limit) {
  CategoryHistory(RepositoryFiles files, Path root) {
    this(files, root.resolve("categories"), BoardFileSize.MAX_BYTES);
  }

  void record(ObservationBatchDbo batch) throws IOException {
    if (!batch.categories().isEmpty()) {
      files.writeText(journal(), JSON.writeValueAsString(batch));
      recover();
    }
  }

  void recover() throws IOException {
    final Path path = journal();
    if (files.regular(path)) {
      apply(JSON.readValue(files.text(path), ObservationBatchDbo.class));
      Files.delete(path);
    }
  }

  private Path journal() {
    return directory.resolveSibling(".tmp/pending.json");
  }

  void apply(ObservationBatchDbo batch) throws IOException {
    if (batch.categories().isEmpty()) {
      return;
    }
    final Path attributes = directory.resolve(".gitattributes");
    if (!files.regular(attributes)) {
      files.writeText(attributes, "*.jsonl -text\n");
    }
    final Map<UUID, List<Path>> parts = parts();
    for (final UUID category : batch.categories().keySet()) {
      final Map<ObservationDbo.Id, ObservationDbo> changes = batch.changes(category);
      final List<Path> existing = parts.getOrDefault(category, List.of());
      update(category, existing, changes);
    }
  }

  private void update(UUID category, List<Path> existing,
      Map<ObservationDbo.Id, ObservationDbo> changes) throws IOException {
    int number = Math.max(existing.size(), 1);
    ObservationPart tail = new ObservationPart(files, path(category, number), limit);
    for (final Path path : existing) {
      if (path.equals(existing.getLast())) {
        tail.update(changes);
      } else {
        final ObservationPart older = new ObservationPart(files, path, limit);
        older.update(changes);
        older.save();
      }
    }
    for (final ObservationDbo row : changes.values()) {
      if (!tail.append(row)) {
        tail.save();
        tail = new ObservationPart(files, path(category, ++number), limit);
        if (!tail.append(row)) {
          throw new IOException("Oversized knowledge observation " + row.id());
        }
      }
    }
    tail.save();
  }

  private Path path(UUID category, int number) {
    return directory.resolve(category + "." + String.format(Locale.ROOT, "%08d", number)
        + ".jsonl");
  }

  private Map<UUID, List<Path>> parts() throws IOException {
    final Map<UUID, List<Path>> parts = new LinkedHashMap<>();
    for (final Path file : files.entries(directory)) {
      final String name = file.getFileName().toString();
      if (name.endsWith(".jsonl")) {
        final UUID category;
        try {
          category = UUID.fromString(name.substring(0, name.indexOf('.')));
        } catch (final IllegalArgumentException invalid) {
          throw new IOException("Invalid knowledge history path " + file, invalid);
        }
        final List<Path> group = parts.computeIfAbsent(category, ignored -> new ArrayList<>());
        if (!file.equals(path(category, group.size() + 1))) {
          throw new IOException("Inconsistent knowledge history sequence at " + file);
        }
        group.add(file);
      }
    }
    return parts;
  }

  void read(UUID category, Consumer<ObservationDbo> collect) throws IOException {
    for (final Path path : parts().getOrDefault(category, List.of())) {
      new ObservationPart(files, path, limit).read(collect);
    }
  }

  void read(Consumer<ObservationDbo> collect) throws IOException {
    for (final List<Path> group : parts().values()) {
      for (final Path path : group) {
        new ObservationPart(files, path, limit).read(collect);
      }
    }
  }
}
