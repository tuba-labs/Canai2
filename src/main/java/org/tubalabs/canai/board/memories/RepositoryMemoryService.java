package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Coordinates repository writes and updates the cache once they succeed. */
final class RepositoryMemoryService implements MemoryService {
  private final MemoryFiles files;
  private MemoryCache cache;

  RepositoryMemoryService(MemoryFiles files) throws IOException {
    this.files = files;
    cache = new MemoryCache(files.load());
  }

  synchronized Optional<MemoryDbo> find(String memoryId) {
    return cache.find(files.path(memoryId));
  }

  @Override
  public synchronized void refresh() throws IOException {
    cache = new MemoryCache(files.load());
  }

  @Override
  public synchronized void saveMemory(MemoryDbo input) {
    final Path file = files.path(input.memoryId());
    final String filename = cache.find(file).map(MemoryDbo::memoryId).orElse(input.memoryId());
    final MemoryDbo memory = MemoryFile.prepare(input, filename);
    try {
      files.save(file.resolveSibling(filename), memory);
    } catch (final IOException e) {
      throw new UncheckedIOException("Could not save memory " + filename, e);
    }
    cache.put(file, memory);
  }

  @Override
  public synchronized Set<MemoryDbo> getMemories() {
    return cache.all();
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
    return cache.categories();
  }
}
