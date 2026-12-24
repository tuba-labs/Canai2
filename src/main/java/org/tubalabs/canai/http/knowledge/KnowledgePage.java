package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.memories.MemoryReview;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.http.FormToken;

@Component
@RequiredArgsConstructor
@Slf4j
class KnowledgePage {
  private final BoardBaseService boards;
  private final BoardMemoryManager knowledge;
  private final BoardTicketManager tickets;
  private final BoardSettingsManager settings;

  BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }

  ModelAndView view(BoardBaseDbo board, HttpSession session, String tab) {
    return view(board, session, tab, false);
  }

  ModelAndView view(BoardBaseDbo board, HttpSession session, String tab, boolean preferProposals) {
    final ModelAndView page = new ModelAndView("board/knowledge")
        .addObject("board", board).addObject("token", FormToken.forSession(session))
        .addObject("tab", tab);
    try {
      page.addObject("knowledgeDisabled", settings.knowledgeDisabled(board));
    } catch (final IOException e) {
      return unavailable(page, e);
    }
    if (tab.equals("entries") || tab.equals("proposals")) {
      try {
        page.addObject("factLimit", settings.boardOverrides(board).factLimit());
      } catch (final IOException e) {
        return unavailable(page, e);
      }
    }
    if (Set.of("entries", "proposals", "history").contains(tab)) {
      try {
        final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
        if (tab.equals("proposals") || preferProposals) {
          final List<MemoryReview> pending = reviews.pending();
          page.addObject("pendingCount", pending.size());
          if (tab.equals("proposals") || !pending.isEmpty()) {
            page.addObject("tab", "proposals")
                .addObject("groups", pending.stream().collect(Collectors.groupingBy(
                    KnowledgePage::category, TreeMap::new, Collectors.toList())))
                .addObject("linkedTickets", links(board,
                    pending.stream().flatMap(item -> item.suggestion().ticket().stream())));
          }
        } else {
          page.addObject("pendingCount", reviews.reviewCounts().pending());
        }
      } catch (final IOException | UncheckedIOException e) {
        log.warn("Could not load Product knowledge proposals for {}", board.id(), e);
        page.addObject("queueUnavailable", true);
        if (tab.equals("proposals")) {
          page.setStatus(HttpStatus.SERVICE_UNAVAILABLE);
        }
      }
    }
    return page;
  }

  private static String category(MemoryReview review) {
    return String.join(", ", review.categories(false));
  }

  Set<TicketId> links(BoardBaseDbo board, Stream<TicketId> ids) {
    return ids.distinct().filter(id -> {
      try {
        return tickets.forBoard(board).tickets().find(id).isPresent();
      } catch (final IOException | TicketStorageException e) {
        log.warn("Could not resolve originating ticket {}", id, e);
        return false;
      }
    }).collect(Collectors.toSet());
  }

  static ModelAndView error(ModelAndView page, HttpStatus status, String message) {
    page.setStatus(status);
    return page.addObject("knowledgeError", message);
  }

  static ModelAndView unavailable(ModelAndView page, Exception cause) {
    log.error("Could not open knowledge catalog", cause);
    return error(page, HttpStatus.SERVICE_UNAVAILABLE, "This catalog is unavailable. Try again.")
        .addObject("unavailable", true);
  }
}
