package org.tubalabs.canai.board.memories;

import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
final class RepositoryMemorySuggestionService implements MemorySuggestionService {
  private final RepositoryMemoryService pending;
  private final MemoryService approved;

  @Override
  public synchronized void saveMemory(MemoryDbo memory) {
    pending.saveMemory(memory);
  }

  @Override
  public synchronized Set<MemoryDbo> get() {
    return pending.getMemories();
  }

  @Override
  public synchronized void rejectMemory(MemoryDbo memory) {
    reviewedSuggestion(memory).ifPresent(pending::deleteMemory);
  }

  @Override
  public synchronized void acceptMemory(MemoryDbo memory) {
    reviewedSuggestion(memory).ifPresent(suggestion -> {
      approved.saveMemory(suggestion);
      pending.deleteMemory(suggestion);
    });
  }

  private Optional<MemoryDbo> reviewedSuggestion(MemoryDbo reviewed) {
    final Optional<MemoryDbo> current = pending.find(reviewed.memoryId());
    current.ifPresent(suggestion -> {
      if (!suggestion.equals(MemoryFile.prepare(reviewed, suggestion.memoryId()))) {
        throw new IllegalStateException("Memory suggestion changed: " + reviewed.memoryId());
      }
    });
    return current;
  }
}
