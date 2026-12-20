package org.tubalabs.canai.board.memories;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Publish the catalog as a unit so ticket reviews can resolve products during Git sync. */
record MemoryCache(Map<Path, MemoryDbo> memories) {
  MemoryCache {
    memories = Map.copyOf(memories);
  }

  Optional<MemoryDbo> find(Path file) {
    return Optional.ofNullable(memories.get(file));
  }

  MemoryCache with(Path file, Optional<MemoryDbo> value) {
    final Map<Path, MemoryDbo> updated = new HashMap<>(memories);
    value.ifPresentOrElse(memory -> updated.put(file, memory), () -> updated.remove(file));
    return new MemoryCache(updated);
  }

  Set<MemoryDbo> all() {
    return Set.copyOf(memories.values());
  }

  Set<MemoryDbo> byCategory(List<String> categories) {
    final Set<String> selected = categories.stream().map(MemoryCategoryName::key)
        .collect(Collectors.toSet());
    return memories.values().stream()
        .filter(memory -> MemoryCategoryName.assigned(memory.category())
            .map(MemoryCategoryName::key).filter(selected::contains).isPresent())
        .collect(Collectors.toUnmodifiableSet());
  }

  List<String> categories() {
    return memories.values().stream().flatMap(memory -> memory.category().stream())
        .distinct().sorted().toList();
  }
}
