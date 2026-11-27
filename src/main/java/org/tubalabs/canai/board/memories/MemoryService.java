package org.tubalabs.canai.board.memories;

import java.util.List;
import java.util.Set;

public interface MemoryService {

  void saveMemory(MemoryDbo memoryDbo);

  Set<MemoryDbo> getMemories();

  Set<MemoryDbo> getMemoriesByCategory(List<String> memoryCategory);

  void deleteMemory(MemoryDbo memory);

  List<String> listCategories();
}
