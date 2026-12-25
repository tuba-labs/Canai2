package org.tubalabs.canai.board.knowledge.usage;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

final class UsageFiles {
  static final JsonMapper JSON = JsonMapper.builder()
      .addModule(new JavaTimeModule()).addModule(new Jdk8Module())
      .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
      .disable(DeserializationFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
      .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();
  private final RepositoryFiles files;
  private final Path root;
  private final CategoryHistory categories;

  UsageFiles(Path board) throws IOException {
    files = new RepositoryFiles(board);
    root = board.toAbsolutePath().normalize().resolve(CanaiDirectory.NAME)
        .resolve("knowledge/.usage");
    categories = new CategoryHistory(files, root);
  }

  <T> T exclusive(IoSupplier<T> operation) throws IOException {
    return new UsageLock(files, root).exclusive(() -> {
      categories.recover();
      return operation.get();
    });
  }

  private Path directory(EntryVersionDbo text) {
    return root.resolve(text.entry().toString()).resolve(text.version().toString());
  }

  void retain(EntryVersionDbo text) throws IOException {
    final Path path = directory(text).resolve("text.json");
    if (!files.regular(path)) {
      files.writeText(path, JSON.writeValueAsString(text));
    }
  }

  void record(ObservationBatchDbo batch) throws IOException {
    categories.record(batch);
  }

  void verify() throws IOException {
    categories.read(row -> {});
    new LegacyObservations(files, root).all();
    final Path pending = root.resolve(".tmp/pending.json");
    if (files.regular(pending)) {
      JSON.readValue(files.text(pending), ObservationBatchDbo.class);
    }
  }

  void migrate(TicketGitRepoStorage tickets) throws IOException {
    new ObservationMigration(new LegacyObservations(files, root), categories).migrate(tickets);
  }

  void rate(EntryVersionDbo text, UUID review, int rating) throws IOException {
    retain(text);
    final GeneralityDbo value = new GeneralityDbo(text.entry(), text.version(), review, rating);
    files.writeText(directory(text).resolve("generality.json"), JSON.writeValueAsString(value));
  }

  private List<EntryVersionDbo> previous(EntryVersionDbo current) throws IOException {
    final List<EntryVersionDbo> versions = new ArrayList<>();
    for (final Path folder : files.entries(root.resolve(current.entry().toString()))) {
      final Path path = folder.resolve("text.json");
      if (!folder.equals(directory(current)) && files.regular(path)) {
        final EntryVersionDbo text = JSON.readValue(files.text(path), EntryVersionDbo.class);
        if (!folder.equals(directory(text))) {
          throw new IOException("Inconsistent knowledge version.");
        }
        versions.add(text);
      }
    }
    versions.sort(Comparator.comparing(EntryVersionDbo::recorded).reversed());
    return versions;
  }

  private Optional<Integer> rating(EntryVersionDbo text) throws IOException {
    final Path path = directory(text).resolve("generality.json");
    if (!files.regular(path)) {
      return Optional.empty();
    }
    final GeneralityDbo value = JSON.readValue(files.text(path), GeneralityDbo.class);
    if (!text.entry().equals(value.entry()) || !text.version().equals(value.version())) {
      throw new IOException("Inconsistent generality rating.");
    }
    return Optional.of(value.rating());
  }

  List<VersionStatistics> compare(EntryVersionDbo current) throws IOException {
    final Map<UUID, Map<UUID, ObservationDbo>> history = new HashMap<>();
    categories.read(row -> {
      if (row.entry().equals(current.entry())) {
        history.computeIfAbsent(row.version(), ignored -> new HashMap<>())
            .merge(row.exchange(), row, UsageFiles::latest);
      }
    });
    final List<EntryVersionDbo> texts = new ArrayList<>();
    texts.add(current);
    texts.addAll(previous(current));
    final List<VersionStatistics> versions = new ArrayList<>();
    final LegacyObservations legacy = new LegacyObservations(files, root);
    for (final EntryVersionDbo text : texts) {
      final Map<UUID, ObservationDbo> rows = history.computeIfAbsent(text.version(),
          ignored -> new HashMap<>());
      for (final ObservationDbo row : legacy.read(directory(text))) {
        rows.merge(row.exchange(), row, (saved, original) -> latest(original, saved));
      }
      versions.add(new VersionStatistics(text, rating(text), rows.values().stream()
          .sorted(Comparator.comparing(ObservationDbo::at).reversed()
              .thenComparing(row -> row.exchange().toString())).toList()));
    }
    return List.copyOf(versions);
  }

  private static ObservationDbo latest(ObservationDbo saved, ObservationDbo incoming) {
    return saved.completed().isEmpty() && incoming.completed().isPresent() ? incoming : saved;
  }
}
