package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/** The memory catalog and cache for one source board checkout. */
public interface MemoryService {

  /** Loads the checkout's memory files into a local cache. */
  static MemoryService open(Path sourceCheckout) throws IOException {
    return new RepositoryMemoryService(new MemoryFiles(sourceCheckout));
  }

  /**
   * Saves a memory by filename, deriving its type and summary from its content.
   *
   * @throws UncheckedIOException if the memory could not be written
   */
  void saveMemory(MemoryDbo memoryDbo);

  Set<MemoryDbo> getMemories();

  Set<MemoryDbo> getMemoriesByCategory(List<String> memoryCategory);

  /**
   * Removes the memory with this filename.
   *
   * @throws UncheckedIOException if the memory could not be deleted
   */
  void deleteMemory(MemoryDbo memory);

  List<String> listCategories();

  /** Reloads the approved catalog after an external change to the source checkout. */
  void refresh() throws IOException;
}
