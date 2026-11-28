package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;
import org.tubalabs.canai.tools.CanaiDirectory;

/** Pending memory proposals for one board. */
public interface MemorySuggestionService {

  static MemorySuggestionService open(Path boardDirectory, MemoryService approved)
      throws IOException {
    final MemoryFiles files = new MemoryFiles(boardDirectory, CanaiDirectory.NAME
        + "/memory-suggestions");
    return new RepositoryMemorySuggestionService(new RepositoryMemoryService(files), approved);
  }

  void saveMemory(MemoryDbo memoryDbo);

  Set<MemoryDbo> get();

  void rejectMemory(MemoryDbo memory);

  void acceptMemory(MemoryDbo memory);
}
