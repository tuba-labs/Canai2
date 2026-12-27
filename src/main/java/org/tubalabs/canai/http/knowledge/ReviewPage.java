package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.memories.MemorySuggestionService.Counts;
import org.tubalabs.canai.board.ticket.TicketId;

@Component
@RequiredArgsConstructor
@Slf4j
public class ReviewPage {
  private final BoardMemoryManager knowledge;
  private final KnowledgePage page;
  private final BoardSettingsManager settings;

  ModelAndView history(BoardBaseDbo board, HttpSession session) {
    final ModelAndView view = page.view(board, session, "history");
    try {
      final List<MemorySuggestionDbo> history = knowledge.suggestionsForBoard(board).history();
      return view.addObject("history", history).addObject("linkedTickets",
          page.links(board, history.stream().flatMap(item -> item.ticket().stream())));
    } catch (final IOException | UncheckedIOException e) {
      return KnowledgePage.unavailable(view, e);
    }
  }

  public void ticketReviews(ModelAndView view, BoardBaseDbo board, TicketId ticket) {
    try {
      final MemorySuggestionService suggestions = knowledge.suggestionsForBoard(board);
      view.addObject("factLimit", settings.boardOverrides(board).factLimit())
          .addObject("knowledgeDisabled", knowledge.disabled(board))
          .addObject("productReviews", suggestions.pending(ticket))
          .addObject("productCounts", suggestions.counts().getOrDefault(ticket, Counts.NONE));
    } catch (final IOException | UncheckedIOException e) {
      log.warn("Could not load Product knowledge suggestions for {}", ticket, e);
      view.addObject("knowledgeError", "Product knowledge suggestions are unavailable.");
    }
  }
}
