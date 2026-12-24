package org.tubalabs.canai.demo;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeBatch;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.KnowledgePlan;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryReview;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.prompts.BoardPromptService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

final class UiDemoMemories {
  static final String IMPLEMENTATION = """
      {"source":"cccccccccccccccccccccccccccccccccccccccc",
       "target":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
       "testingCommit":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
       "outcome":"implemented","summary":"Saved filter preferences. One goal needs a larger board.",
       "goalResults":[
         {"goalId":"%%s","verdict":"PASSED","comment":"Reloaded the board.",
          "observed":"The priority filter stayed selected."},
         {"goalId":"%%s","verdict":"UNABLE_TO_TEST","comment":"The board had no hidden tickets.",
          "manualCheck":"Clear a filter that hides at least one ticket."}
       ],
       "report":{"excitement":"AVERAGE",
         "paragraphs":["Board filters are saved.","Return to view them."],"images":[]},
       "lessons":[],"proposedProductKnowledge":[
         {"operation":"create","summary":"Shared screens","category":"Board",
          "quote":"Clear my filters on sign-out.","source":"Demo brief",
          "justification":"The sign-out request covers personal filters.",
          "content":"Clear personal filters when signing out on shared screens."},
         {"operation":"create","summary":"Global filters","category":"Board",
          "quote":"Use filters across all boards.","source":"Demo brief",
          "justification":"The request explicitly covers every board.",
          "content":"Apply each filter to every open board."},
         {"operation":"update","entryId":"%s","summary":"Per-tab filters",
          "category":"Testing",
          "quote":"Let each tab show a different queue.","source":"Demo brief",
          "justification":"Different queues require separate tab filters.",
          "content":"Keep filters independent across tabs so operators can compare queues."},
         {"operation":"create","summary":"Clear focus","category":"Accessibility",
          "quote":"Leave focus on Clear after reset.","source":"Demo brief",
          "justification":"The request specifies focus after resetting.",
          "content":"Keep focus on Clear after resetting filters for keyboard-only operators."}
       ]}
      """.formatted(MemoryDbo.entryId("board-filters.md"));

  private UiDemoMemories() {
  }

  static void seed(MemoryService memories) throws IOException {
    for (final String category : List.of(UiDemoTickets.CATEGORY, "Accessibility", "Testing",
        "Release")) {
      memories.createCategory(category);
    }
    memories.saveMemory(MemoryDbo.draft("board-filters.md", List.of(UiDemoTickets.CATEGORY),
        "Board filters belong to the current board and persist across reloads.")
        .toBuilder().memorySummary("Saved board filters").build());
    memories.saveMemory(MemoryDbo.draft("keyboard-focus.md",
        List.of("Accessibility"),
        "When a dialog closes, return focus to the control that opened it.")
        .toBuilder().memorySummary("Focus after closing dialogs").build());
    memories.saveMemory(MemoryDbo.draft("filter-checklist.md", List.of("Testing"), """
        How to verify saved board filters.

        1. Open a board, select a category filter, and reload the page.
        2. Switch to a second board and check that its selection is independent.
        3. Return to the first board and clear the filter. Reload to check that all tickets
           are still visible.
        """).toBuilder().memorySummary("Filter checklist").build());
  }

  static void lessons(LessonService lessons, TicketId archived) throws IOException {
    final KnowledgeOrigin origin = new KnowledgeOrigin(archived, UUID.randomUUID(),
        "a5b462c0123456789abcdef0123456789abcdef0");
    lessons.create("Check filter changes during a refresh",
        "Delay the first response until the second filter has loaded. Verify the newer selection.",
        List.of("Testing"), Optional.of(origin));
    lessons.create("Verify keyboard focus after closing a dialog",
        "Use Escape to close the dialog, then press Tab to check the next control.",
        List.of("Accessibility"), Optional.empty());
  }

  static void review(MemorySuggestionService suggestions, BoardPromptService prompts, TicketId id,
      String implementation) throws IOException {
    final PromptReply.Implementation reply = (PromptReply.Implementation) prompts
        .render(PromptType.IMPLEMENTATION, new PromptInput.Saved(id)).validateReply(implementation);
    final Optional<TicketId> ticket = Optional.of(id);
    final KnowledgeSnapshot snapshot = suggestions.snapshot();
    final KnowledgeBatch batch = new KnowledgeBatch(id, UUID.randomUUID(), snapshot.revisions(),
        reply.proposedProductKnowledge(), reply.lessons(), List.of());
    final List<UUID> proposals = suggestions.submitAll(batch.resolve(snapshot).products().stream()
        .map(KnowledgePlan.Product::proposal).toList(), ticket);
    final String edited = "Clear personal filters at sign-out. "
        + "Shift changes often reuse the same workstation.";
    suggestions.accept(proposals.getFirst(), ticket, "",
        new MemoryReview.Edit(MemoryReview.Mode.NEW, edited, false));
    suggestions.reject(proposals.get(1), ticket);
  }
}
