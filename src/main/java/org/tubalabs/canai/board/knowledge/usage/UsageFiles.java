package org.tubalabs.canai.board.knowledge.usage;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

final class UsageFiles {
  private static final JsonMapper JSON = JsonMapper.builder()
      .addModule(new JavaTimeModule()).addModule(new Jdk8Module())
      .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();
  private final RepositoryFiles files;
  private final Path root;

  UsageFiles(Path board) throws IOException {
    files = new RepositoryFiles(board);
    root = board.toAbsolutePath().normalize().resolve(CanaiDirectory.NAME)
        .resolve("knowledge/.usage");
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

  void record(EntryVersionDbo text, ObservationDbo observation) throws IOException {
    retain(text);
    final Path path = directory(text).resolve("history").resolve(observation.exchange() + ".json");
    if (files.regular(path) && (observation.completed().isEmpty()
        || JSON.readValue(files.text(path), ObservationDbo.class).completed().isPresent())) {
      return;
    }
    files.writeText(path, JSON.writeValueAsString(observation));
  }

  void rate(EntryVersionDbo text, UUID review, int rating) throws IOException {
    retain(text);
    final GeneralityDbo value = new GeneralityDbo(text.entry(), text.version(), review, rating);
    files.writeText(directory(text).resolve("generality.json"), JSON.writeValueAsString(value));
  }

  List<EntryVersionDbo> previous(EntryVersionDbo current) throws IOException {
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

  VersionStatistics statistics(EntryVersionDbo text) throws IOException {
    final Path folder = directory(text);
    final Optional<Integer> score = rating(text);
    final List<ObservationDbo> history = new ArrayList<>();
    for (final Path path : files.entries(folder.resolve("history"))) {
      if (path.getFileName().toString().endsWith(".json")) {
        final ObservationDbo item = JSON.readValue(files.text(path), ObservationDbo.class);
        if (!item.entry().equals(text.entry()) || !item.version().equals(text.version())
            || !path.getFileName().toString().equals(item.exchange() + ".json")) {
          throw new IOException("Inconsistent knowledge observation.");
        }
        history.add(item);
      }
    }
    history.sort(Comparator.comparing(ObservationDbo::at).reversed());
    return new VersionStatistics(text, score, List.copyOf(history));
  }
}
