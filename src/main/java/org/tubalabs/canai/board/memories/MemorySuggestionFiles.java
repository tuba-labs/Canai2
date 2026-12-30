package org.tubalabs.canai.board.memories;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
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
  private final Path board;
  private final KnowledgeFiles knowledge;

  MemorySuggestionFiles(Path boardDirectory) throws IOException {
    files = new RepositoryFiles(boardDirectory);
    knowledge = new KnowledgeFiles(boardDirectory);
    board = boardDirectory.toAbsolutePath().normalize();
    queue = board.resolve(DIRECTORY).resolve(".queue");
  }

  boolean at(Path directory) {
    return board.equals(directory.toAbsolutePath().normalize());
  }

  ReviewCache load(List<KnowledgePublicationDbo> publications) throws IOException {
    final List<MemorySuggestionDbo> suggestions = list(publications);
    // A staged fact is invisible until the original review commits this exact batch.
    final Set<UUID> committed = suggestions.stream().flatMap(item -> item.decision().stream())
        .flatMap(decision -> decision.split().stream()).collect(Collectors.toSet());
    suggestions.removeIf(item -> item.splitFrom().isPresent()
        && !committed.contains(item.splitFrom().orElseThrow()));
    importLegacy(new MemoryFiles(board, DIRECTORY), suggestions);
    return new ReviewCache(suggestions);
  }

  private List<MemorySuggestionDbo> list(List<KnowledgePublicationDbo> publications)
      throws IOException {
    final List<MemorySuggestionDbo> suggestions = new ArrayList<>();
    read(queue, suggestions);
    for (final KnowledgePublicationDbo published : publications) {
      read(knowledge.reviews(published.origin().exchange()), suggestions);
    }
    return suggestions;
  }

  KnowledgeFiles knowledge() {
    return knowledge;
  }

  private void read(Path folder, List<MemorySuggestionDbo> suggestions) throws IOException {
    for (final Path file : files.entries(folder)) {
      if (!file.getFileName().toString().endsWith(".yml")) {
        continue;
      }
      suggestions.add(read(file));
    }
  }

  boolean current(MemorySuggestionDbo suggestion) throws IOException {
    return suggestion.equals(read(path(suggestion)));
  }

  private MemorySuggestionDbo read(Path file) throws IOException {
    try (final InputStream input = files.input(file)) {
      final MemorySuggestionDbo suggestion = YAML.readValue(input, MemorySuggestionDbo.class);
      if (suggestion == null || !file.equals(path(suggestion))) {
        throw new IOException("Invalid Product knowledge suggestion at " + file);
      }
      return suggestion;
    }
  }

  void save(MemorySuggestionDbo suggestion) throws IOException {
    files.writeText(path(suggestion), YAML.writeValueAsString(suggestion));
  }

  void prepareDeletion(MemorySuggestionDbo closed) throws IOException {
    files.writeText(queue.resolve(".deletion"), YAML.writeValueAsString(closed));
  }

  void finishDeletion(MemorySuggestionDbo closed) throws IOException {
    save(closed);
    Files.delete(queue.resolve(".deletion"));
  }

  // Never replay a deletion. Only complete the receipt if the reviewed file is already gone.
  boolean recoverDeletion(MemoryCache cache) throws IOException {
    final Path journal = queue.resolve(".deletion");
    if (!files.regular(journal)) {
      return false;
    }
    final MemorySuggestionDbo closed = YAML.readValue(files.text(journal),
        MemorySuggestionDbo.class);
    final MemoryDbo previous = closed.decision().filter(MemorySuggestionDbo.Decision::deleted)
        .flatMap(MemorySuggestionDbo.Decision::previous).orElseThrow(() ->
            new IOException("Invalid deletion receipt."));
    if (current(closed) || cache.entry(previous.entryId().toString()).isPresent()) {
      Files.delete(journal);
      return false;
    }
    if (!current(closed.toBuilder().decision(Optional.empty()).build())) {
      throw new IOException("Conflicting review during Product knowledge deletion.");
    }
    finishDeletion(closed);
    return true;
  }

  void record(MemorySuggestionDbo suggestion, RepositoryMemoryService catalog) throws IOException {
    save(suggestion);
    final MemoryCache cache = catalog.cache();
    catalog.publish(cache.toBuilder().reviews(cache.reviews().with(suggestion)).build());
  }

  private Path path(MemorySuggestionDbo suggestion) {
    return suggestion.origin().map(origin -> knowledge.reviews(origin.exchange()))
        .orElse(queue).resolve(suggestion.id() + ".yml");
  }

  private void importLegacy(MemoryFiles legacy, List<MemorySuggestionDbo> suggestions)
      throws IOException {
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
    long sequence = suggestions.stream().mapToLong(MemorySuggestionDbo::sequence).max().orElse(0);
    for (final LegacySuggestion old : previous) {
      final MemoryDbo memory = old.memory();
      final UUID id = UUID.nameUUIDFromBytes(("legacy:" + memory.revision()).getBytes(UTF_8));
      if (!files.regular(queue.resolve(id + ".yml"))) {
        sequence = Math.incrementExact(sequence);
        final MemoryProposal proposal = new MemoryProposal.Create(memory.memoryId(),
            memory.category(), memory.memory());
        final MemorySuggestionDbo item = new MemorySuggestionDbo(id, sequence, Optional.empty(),
            proposal, Optional.empty(), Optional.empty());
        save(item);
        suggestions.add(item);
      }
      legacy.delete(old.file());
    }
  }

  private record LegacySuggestion(Path file, MemoryDbo memory, FileTime modified) {
  }
}
