package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.memories.MemorySuggestionService.Counts;
import org.tubalabs.canai.board.memories.MemorySuggestionService.Queue;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.tools.CanaiDirectory;

@Component
@RequiredArgsConstructor
@Slf4j
public class MemoryPage {
  private final BoardMemoryManager memories;

  ModelAndView saved(BoardBaseDbo board, HttpSession session, String filename) throws IOException {
    final MemoryService catalog = memories.forBoard(board);
    final List<MemoryDbo> saved = savedMemories(catalog);
    final MemoryDbo selected = filename.isEmpty() ? saved.stream().findFirst().orElse(null)
        : catalog.find(filename).orElse(null);
    final ModelAndView page = library(board, session, saved)
        .addObject("selectedMemory", selected);
    if (selected != null) {
      page.addObject("revision", selected.revision())
          .addObject("categories", String.join(", ", selected.category()))
          .addObject("body", selected.memory());
    } else if (!filename.isEmpty()) {
      page.setStatus(HttpStatus.NOT_FOUND);
      page.addObject("memoryError", "This memory is no longer saved.");
    }
    return page;
  }

  ModelAndView newMemory(BoardBaseDbo board, HttpSession session, MemoryForm form)
      throws IOException {
    return library(board, session, savedMemories(memories.forBoard(board)))
        .addObject("creating", true)
        .addObject("filename", form.filename())
        .addObject("categories", form.categories())
        .addObject("body", form.body());
  }

  private ModelAndView library(BoardBaseDbo board, HttpSession session, List<MemoryDbo> saved)
      throws IOException {
    return page(board, session, false, memories.suggestionsForBoard(board).queue())
        .addObject("savedMemories", saved);
  }

  private static List<MemoryDbo> savedMemories(MemoryService catalog) {
    return catalog.getMemories().stream()
        .sorted(Comparator.comparing(MemoryDbo::memoryId, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(MemoryDbo::memoryId)).toList();
  }

  ModelAndView proposed(BoardBaseDbo board, HttpSession session) throws IOException {
    final Queue queue = memories.suggestionsForBoard(board).queue();
    return page(board, session, true, queue).addObject("review", queue.next().orElse(null));
  }

  ModelAndView history(BoardBaseDbo board, HttpSession session) throws IOException {
    final MemorySuggestionService suggestions = memories.suggestionsForBoard(board);
    return page(board, session, false, suggestions.queue())
        .addObject("memoryHistory", suggestions.history());
  }

  public void ticketReviews(ModelAndView view, BoardBaseDbo board, TicketId ticket) {
    try {
      final MemorySuggestionService suggestions = memories.suggestionsForBoard(board);
      view.addObject("memoryReviews", suggestions.pending(ticket))
          .addObject("memoryCounts", suggestions.counts().getOrDefault(ticket, Counts.NONE));
      editor(view);
    } catch (final IOException e) {
      log.warn("Could not load memory proposals for {}", ticket, e);
      view.addObject("memoryError", "Memory proposals are unavailable.");
    }
  }

  private static ModelAndView page(BoardBaseDbo board, HttpSession session, boolean proposed,
      Queue queue) {
    return editor(new ModelAndView("board/memories"))
        .addObject("board", board)
        .addObject("token", FormToken.forSession(session))
        .addObject("proposed", proposed)
        .addObject("pendingCount", queue.size());
  }

  private static ModelAndView editor(ModelAndView view) {
    return view.addObject("factLimit", MemoryDbo.FACT_CHARACTER_LIMIT)
        .addObject("memoryDirectory", CanaiDirectory.NAME + "/memories/");
  }
}
