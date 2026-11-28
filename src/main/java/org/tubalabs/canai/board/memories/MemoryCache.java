package org.tubalabs.canai.board.memories;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/** In-memory catalog accessed under the repository memory service's lock. */
@RequiredArgsConstructor
final class MemoryCache {
  private final Map<Path, MemoryDbo> memories;

  Optional<MemoryDbo> find(Path file) {
    return Optional.ofNullable(memories.get(file));
  }

  void put(Path file, MemoryDbo memory) {
    memories.put(file, memory);
  }

  void remove(Path file) {
    memories.remove(file);
  }

  Set<MemoryDbo> all() {
    return Set.copyOf(memories.values());
  }

  Set<MemoryDbo> byCategory(List<String> categories) {
    final Set<String> selected = Set.copyOf(categories);
    return memories.values().stream()
        .filter(memory -> !Collections.disjoint(selected, memory.category()))
        .collect(Collectors.toUnmodifiableSet());
  }

  List<String> categories() {
    return memories.values().stream().flatMap(memory -> memory.category().stream())
        .distinct().sorted().toList();
  }
}
