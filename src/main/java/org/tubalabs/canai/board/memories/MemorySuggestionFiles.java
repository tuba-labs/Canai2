package org.tubalabs.canai.board.memories;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;
import org.tubalabs.canai.tools.RepositoryYaml;

final class MemorySuggestionFiles {
  private static final String DIRECTORY = CanaiDirectory.NAME + "/memory-suggestions";
  private static final YAMLMapper YAML = RepositoryYaml.builder()
      .addModule(new JavaTimeModule())
      .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
      .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
  private final RepositoryFiles files;
  private final Path queue;
  private final KnowledgeFiles knowledge;

  MemorySuggestionFiles(Path boardDirectory) throws IOException {
    files = new RepositoryFiles(boardDirectory);
    knowledge = new KnowledgeFiles(boardDirectory);
    queue = boardDirectory.toAbsolutePath().normalize().resolve(DIRECTORY).resolve(".queue");
    importLegacy(new MemoryFiles(boardDirectory, DIRECTORY));
  }

  List<MemorySuggestionDbo> list() throws IOException {
    final List<MemorySuggestionDbo> suggestions = new ArrayList<>();
    read(queue, suggestions);
    for (final KnowledgePublicationDbo published : knowledge.publications(true)) {
      read(knowledge.reviews(published.origin().exchange()), suggestions);
    }
    return suggestions.stream().sorted(Comparator.comparingLong(MemorySuggestionDbo::sequence)
        .thenComparing(MemorySuggestionDbo::id)).toList();
  }

  KnowledgeFiles knowledge() {
    return knowledge;
  }

  private void read(Path folder, List<MemorySuggestionDbo> suggestions) throws IOException {
    for (final Path file : files.entries(folder)) {
      if (!file.getFileName().toString().endsWith(".yml")) {
        continue;
      }
      try (final InputStream input = files.input(file)) {
        final MemorySuggestionDbo suggestion = YAML.readValue(input, MemorySuggestionDbo.class);
        if (suggestion == null || !file.equals(path(suggestion))) {
          throw new IOException("Invalid Product knowledge suggestion at " + file);
        }
        suggestions.add(suggestion);
      }
    }
  }

  void save(MemorySuggestionDbo suggestion) throws IOException {
    files.writeText(path(suggestion), YAML.writeValueAsString(suggestion));
  }

  private Path path(MemorySuggestionDbo suggestion) {
    return suggestion.origin().map(origin -> knowledge.reviews(origin.exchange()))
        .orElse(queue).resolve(suggestion.id() + ".yml");
  }

  private void importLegacy(MemoryFiles legacy) throws IOException {
    final List<LegacySuggestion> previous = new ArrayList<>();
    for (final Map.Entry<Path, MemoryDbo> entry : legacy.load().entrySet()) {
      if (MemoryCategoryName.assigned(entry.getValue().category()).isEmpty()) {
        continue;
      }
      previous.add(new LegacySuggestion(entry.getKey(), entry.getValue(),
          legacy.modified(entry.getKey())));
    }
    if (previous.isEmpty()) {
      return;
    }
    previous.sort(Comparator.comparing(LegacySuggestion::modified)
        .thenComparing(LegacySuggestion::file));
    long sequence = list().stream().mapToLong(MemorySuggestionDbo::sequence).max().orElse(0);
    for (final LegacySuggestion old : previous) {
      final MemoryDbo memory = old.memory();
      final UUID id = UUID.nameUUIDFromBytes(("legacy:" + memory.revision()).getBytes(UTF_8));
      if (!files.regular(queue.resolve(id + ".yml"))) {
        sequence = Math.incrementExact(sequence);
        save(new MemorySuggestionDbo(id, sequence, Optional.empty(), new MemoryProposal.Create(
            memory.memoryId(), memory.category(), memory.memory()), Optional.empty(),
            Optional.empty()));
      }
      legacy.delete(old.file());
    }
  }

  private record LegacySuggestion(Path file, MemoryDbo memory, FileTime modified) {
  }
}
