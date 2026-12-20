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
import org.tubalabs.canai.board.knowledge.LessonDbo;

/** Coordinates repository writes and updates the cache once they succeed. */
final class RepositoryMemoryService implements MemoryService {
  private final MemoryFiles files;
  private final CategoryInstructionFiles instructionFiles;
  private Map<String, CategoryInstructionsDbo> instructions;
  private volatile MemoryCache cache;
  private volatile Optional<List<String>> categories;
  private List<String> savedCategories;
  private List<LessonDbo> lessons;

  RepositoryMemoryService(MemoryFiles files) throws IOException {
    this.files = files;
    instructionFiles = files.instructions();
    refresh();
  }

  @Override
  public Optional<MemoryDbo> find(String memoryId) {
    final MemoryCache published = cache;
    return published.find(files.path(memoryId)).or(() -> published.all().stream()
        .filter(entry -> entry.entryId().toString().equals(memoryId)).findFirst());
  }

  @Override
  public synchronized void refresh() throws IOException {
    lessons = null;
    refreshProducts();
  }

  @Override
  public synchronized void refreshProducts() throws IOException {
    final MemoryCache loaded = new MemoryCache(files.load());
    final List<String> categories = files.loadCategories();
    instructions = instructionFiles.load();
    cache = loaded;
    savedCategories = categories;
    updateCategories();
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
      throw new UncheckedIOException("Could not save entry " + filename, e);
    }
  }

  @Override
  public synchronized void saveReviewed(MemoryDbo input, String expectedRevision) {
    final Path file = files.path(input.memoryId());
    try {
      final Optional<MemoryDbo> saved = files.find(file);
      final String filename = saved.map(MemoryDbo::memoryId).orElse(input.memoryId());
      final MemoryDbo result = MemoryFile.prepare(input, filename);
      cache = cache.with(file, saved);
      updateCategories();
      if (saved.filter(result::equals).isPresent()) {
        return;
      }
      if (!saved.map(MemoryDbo::revision).orElse("").equals(expectedRevision)) {
        throw new MemoryReviewConflict("The saved entry changed. Review the current version.");
      }
      publish(file, result);
    } catch (final IOException e) {
      throw new UncheckedIOException("Could not save entry " + input.memoryId(), e);
    }
  }

  private void publish(Path file, MemoryDbo memory) throws IOException {
    files.save(file.resolveSibling(memory.memoryId()), memory);
    cache = cache.with(file, Optional.of(memory));
    updateCategories();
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
      throw new UncheckedIOException("Cannot resolve entry " + memoryId, e);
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
      throw new UncheckedIOException("Could not delete entry " + memory.memoryId(), e);
    }
    cache = cache.with(file, Optional.empty());
    updateCategories();
  }

  @Override
  public Optional<List<String>> displayCategories() {
    return categories;
  }

  @Override
  public synchronized List<LessonDbo> lessons() throws IOException {
    if (lessons == null) {
      lessons = files.lessons();
    }
    return lessons;
  }

  @Override
  public synchronized void refreshCategories() {
    lessons = null;
    updateCategories();
  }

  private void updateCategories() {
    try {
      listCategories();
    } catch (final UncheckedIOException e) {
      categories = Optional.empty();
    }
  }

  @Override
  public synchronized List<String> listCategories() {
    final Map<String, String> categories = new TreeMap<>();
    try {
      final List<String> configured = instructions.values().stream()
          .map(CategoryInstructionsDbo::category).toList();
      final List<String> advisory = lessons().stream()
          .flatMap(lesson -> lesson.categories().stream()).toList();
      Stream.of(savedCategories, configured, cache.categories(), advisory)
          .flatMap(List::stream).forEach(name ->
              categories.putIfAbsent(MemoryCategoryName.key(name), name));
    } catch (final IOException e) {
      throw new UncheckedIOException("Cannot load Lesson categories.", e);
    }
    final List<String> names = categories.values().stream().sorted().toList();
    this.categories = Optional.of(names);
    return names;
  }

  @Override
  public synchronized List<CategoryInstructionsDbo> categoryInstructions(List<String> selected) {
    final Map<String, CategoryInstructionsDbo> result = new TreeMap<>();
    for (final String name : selected) {
      final String key = MemoryCategoryName.key(name);
      result.putIfAbsent(key, instructions.getOrDefault(key,
          new CategoryInstructionsDbo(name, "")));
    }
    return List.copyOf(result.values());
  }

  @Override
  public synchronized void saveCategoryInstructions(String category, String markdown,
      String expectedRevision) throws IOException {
    if (!listCategories().contains(category)) {
      throw new MemoryReviewConflict("Category unavailable. Reopen the category list.");
    }
    final String key = MemoryCategoryName.key(category);
    final CategoryInstructionsDbo current = instructions.getOrDefault(key,
        new CategoryInstructionsDbo(category, ""));
    if (!current.revision().equals(expectedRevision)) {
      throw new MemoryReviewConflict("Category instructions changed. Reload before saving.");
    }
    if (markdown.isBlank()) {
      instructionFiles.clear(key);
      instructions.remove(key);
    } else {
      final CategoryInstructionsDbo entry = new CategoryInstructionsDbo(
          MemoryCategoryName.require(category), markdown);
      instructionFiles.save(entry);
      instructions.put(key, entry);
    }
    updateCategories();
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
    updateCategories();
    return name;
  }
}
