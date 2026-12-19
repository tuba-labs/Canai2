package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/** Coordinates repository writes and updates the cache once they succeed. */
final class RepositoryMemoryService implements MemoryService {
  private final MemoryFiles files;
  private MemoryCache cache;
  private List<String> savedCategories;

  RepositoryMemoryService(MemoryFiles files) throws IOException {
    this.files = files;
    refresh();
  }

  @Override
  public synchronized Optional<MemoryDbo> find(String memoryId) {
    return cache.find(files.path(memoryId)).or(() -> cache.all().stream()
        .filter(entry -> entry.entryId().toString().equals(memoryId)).findFirst());
  }

  @Override
  public synchronized void refresh() throws IOException {
    final MemoryCache loaded = new MemoryCache(files.load());
    final List<String> categories = files.loadCategories();
    cache = loaded;
    savedCategories = categories;
  }

  @Override
  public synchronized void saveMemory(MemoryDbo input) {
    final Path file = files.path(input.memoryId());
    final String filename = cache.find(file).map(MemoryDbo::memoryId).orElse(input.memoryId());
    final MemoryDbo prepared = MemoryFile.prepare(input, filename);
    final MemoryDbo memory = cache.find(file).map(existing -> prepared.toBuilder()
        .entryId(existing.entryId()).title(existing.title()).build()).orElse(prepared);
    try {
      publish(file, memory);
    } catch (final IOException e) {
      throw new UncheckedIOException("Could not save memory " + filename, e);
    }
  }

  @Override
  public synchronized void saveReviewed(MemoryDbo input, String expectedRevision) {
    final Path file = files.path(input.memoryId());
    try {
      final Optional<MemoryDbo> saved = files.find(file);
      final String filename = saved.map(MemoryDbo::memoryId).orElse(input.memoryId());
      final MemoryDbo result = MemoryFile.prepare(input, filename);
      saved.ifPresentOrElse(memory -> cache.put(file, memory), () -> cache.remove(file));
      if (saved.filter(result::equals).isPresent()) {
        return;
      }
      if (!saved.map(MemoryDbo::revision).orElse("").equals(expectedRevision)) {
        throw new MemoryReviewConflict("The saved memory changed. Review the current version.");
      }
      publish(file, result);
    } catch (final IOException e) {
      throw new UncheckedIOException("Could not save memory " + input.memoryId(), e);
    }
  }

  private void publish(Path file, MemoryDbo memory) throws IOException {
    files.save(file.resolveSibling(memory.memoryId()), memory);
    cache.put(file, memory);
  }

  @Override
  public synchronized Set<MemoryDbo> getMemories() {
    return cache.all();
  }

  @Override
  public Optional<String> repositoryPath(String memoryId) {
    try {
      return files.relativePath(memoryId);
    } catch (final IOException e) {
      throw new UncheckedIOException("Cannot resolve memory " + memoryId, e);
    }
  }

  @Override
  public synchronized Set<MemoryDbo> getMemoriesByCategory(List<String> memoryCategory) {
    return cache.byCategory(memoryCategory);
  }

  @Override
  public synchronized void deleteMemory(MemoryDbo memory) {
    final Path file = files.path(memory.memoryId());
    try {
      files.delete(file);
    } catch (final IOException e) {
      throw new UncheckedIOException("Could not delete memory " + memory.memoryId(), e);
    }
    cache.remove(file);
  }

  @Override
  public synchronized List<String> listCategories() {
    final Map<String, String> categories = new TreeMap<>();
    try {
      Stream.of(savedCategories, cache.categories(), files.lessonCategories())
          .flatMap(List::stream).forEach(name ->
              categories.putIfAbsent(MemoryCategoryName.key(name), name));
    } catch (final IOException e) {
      throw new UncheckedIOException("Cannot load Lesson categories.", e);
    }
    return categories.values().stream().sorted().toList();
  }

  @Override
  public synchronized String createCategory(String input) throws IOException {
    final String name = MemoryCategoryName.normalize(input);
    final String key = MemoryCategoryName.key(name);
    final Optional<String> existing = listCategories().stream()
        .filter(category -> MemoryCategoryName.key(category).equals(key)).findFirst();
    if (existing.isPresent()) {
      return existing.get();
    }
    final List<String> added = Stream.concat(savedCategories.stream(), Stream.of(name))
        .sorted().toList();
    files.saveCategories(added);
    savedCategories = added;
    return name;
  }
}
