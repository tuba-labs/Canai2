package org.tubalabs.canai.board.memories;

import java.util.List;
import lombok.NonNull;

public record MemoryDbo(
    @NonNull String memoryId,
    @NonNull List<String> category,
    @NonNull String memorySummary,
    @NonNull String memory) {
}
