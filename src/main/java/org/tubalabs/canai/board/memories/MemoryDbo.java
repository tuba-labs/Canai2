package org.tubalabs.canai.board.memories;

import java.util.List;
import lombok.Builder;
import lombok.NonNull;

/** A memory identified by its filename in the source checkout. */
@Builder(toBuilder = true)
public record MemoryDbo(
    @NonNull String memoryId,
    boolean isFact,
    @NonNull List<String> category,
    @NonNull String memorySummary,
    @NonNull String memory) {
  public MemoryDbo {
    category = List.copyOf(category);
  }
}
