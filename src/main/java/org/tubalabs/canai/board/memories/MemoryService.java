package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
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

  Optional<MemoryDbo> find(String filename);

  /** Publishes a reviewed value against the saved revision, or an empty revision for a new file. */
  void saveReviewed(MemoryDbo memory, String expectedRevision);

  Set<MemoryDbo> getMemories();

  Optional<String> repositoryPath(String memoryId);

  Set<MemoryDbo> getMemoriesByCategory(List<String> memoryCategory);

  /**
   * Removes the memory with this filename.
   *
   * @throws UncheckedIOException if the memory could not be deleted
   */
  void deleteMemory(MemoryDbo memory);

  List<String> listCategories();

  /** Creates a board category or returns the existing category with a matching name. */
  String createCategory(String name) throws IOException;

  /** Reloads the approved catalog after an external change to the source checkout. */
  void refresh() throws IOException;
}
