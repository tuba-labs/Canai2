package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryReview;
import org.tubalabs.canai.board.memories.MemoryReview.Mode;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionService.Queue;
import org.tubalabs.canai.tools.CanaiDirectory;

@Component
@RequiredArgsConstructor
class MemoryPage {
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
    final ModelAndView page = page(board, session, true, queue);
    queue.next().ifPresent(review -> addReview(page, review));
    return page;
  }

  private static ModelAndView page(BoardBaseDbo board, HttpSession session, boolean proposed,
      Queue queue) {
    return new ModelAndView("board/memories")
        .addObject("board", board)
        .addObject("token", FormToken.forSession(session))
        .addObject("proposed", proposed)
        .addObject("pendingCount", queue.size())
        .addObject("factLimit", MemoryDbo.FACT_CHARACTER_LIMIT)
        .addObject("memoryDirectory", CanaiDirectory.NAME + "/memories/");
  }

  private static void addReview(ModelAndView page, MemoryReview review) {
    final boolean existing = review.saved().isPresent();
    final String body = existing ? review.appendedBody() : review.suggestion().proposal().content();
    page.addObject("review", review)
        .addObject("saved", review.saved().orElse(null))
        .addObject("categoryChange", review.categoryRequest().orElse(null))
        .addObject("mode", existing ? Mode.APPEND : Mode.NEW)
        .addObject("body", body);
  }
}
