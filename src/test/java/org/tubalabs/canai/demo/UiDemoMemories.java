package org.tubalabs.canai.demo;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryProposal;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionService;

final class UiDemoMemories {
  private UiDemoMemories() {
  }

  static void seed(MemoryService memories, MemorySuggestionService suggestions) throws IOException {
    for (final String category : List.of(UiDemoTickets.CATEGORY, "Accessibility", "Testing",
        "Release")) {
      memories.createCategory(category);
    }
    memories.saveMemory(MemoryDbo.draft("board-filters.md", List.of(UiDemoTickets.CATEGORY),
        "Board filters belong to the current board and persist across reloads."));
    memories.saveMemory(MemoryDbo.draft("keyboard-focus.md",
        List.of(UiDemoTickets.CATEGORY, "Accessibility"),
        "When a dialog closes, return focus to the control that opened it."));
    memories.saveMemory(MemoryDbo.draft("filter-checklist.md", List.of("Testing"), """
        How to verify saved board filters.

        1. Open a board, select a category filter, and reload the page.
        2. Switch to a second board and check that its selection is independent.
        3. Return to the first board and clear the filter. Reload to check that all tickets
           are still visible.
        """));
    suggestions.submit(new MemoryProposal.Create("release-verification.md", List.of("Release"),
        "Record the exact revision verified by the release smoke tests."), Optional.empty());
  }
}
