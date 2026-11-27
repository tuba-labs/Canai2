package org.tubalabs.canai.board.memories;

import java.util.Set;

public interface MemorySuggestionService {

  void saveMemory(MemoryDbo memoryDbo);

  Set<MemoryDbo> get();

  void rejectMemory(MemoryDbo memory);

  void acceptMemory(MemoryDbo memory);
}
