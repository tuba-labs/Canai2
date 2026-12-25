package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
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
import org.tubalabs.canai.app.dream.DreamReports;
import org.tubalabs.canai.app.dream.DreamReports.Report;
import org.tubalabs.canai.app.dream.DreamReviewDbo;
import org.tubalabs.canai.app.dream.DreamReviewDbo.Dismissal;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;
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
  private final DreamReports dreams;

  BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }

  int factLimit(BoardBaseDbo board) throws IOException {
    return settings.boardOverrides(board).factLimit();
  }

  ModelAndView view(BoardBaseDbo board, HttpSession session, String tab) {
    final ModelAndView page = new ModelAndView("board/knowledge")
        .addObject("board", board).addObject("token", FormToken.forSession(session))
        .addObject("tab", tab);
    try {
      page.addObject("knowledgeDisabled", settings.knowledgeDisabled(board));
      if (Set.of("browse", "entries", "lessons", "proposals", "history").contains(tab)) {
        findings(page, board, tab);
      }
    } catch (final IOException e) {
      return unavailable(page, e);
    }
    if (tab.equals("entries") || tab.equals("proposals")) {
      try {
        page.addObject("factLimit", factLimit(board));
      } catch (final IOException e) {
        return unavailable(page, e);
      }
    }
    if (Set.of("browse", "entries", "proposals", "history").contains(tab)) {
      try {
        final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
        if (tab.equals("proposals")) {
          final List<MemoryReview> pending = reviews.pending();
          page.addObject("proposalCategories", knowledge.forBoard(board).listCategories());
          page.addObject("pendingCount", pending.size());
          page.addObject("groups", pending.stream().collect(Collectors.groupingBy(
              KnowledgePage::category, TreeMap::new, Collectors.toList())))
              .addObject("linkedTickets", links(board,
                  pending.stream().flatMap(item -> item.suggestion().ticket().stream())));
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

  private void findings(ModelAndView page, BoardBaseDbo board, String tab) throws IOException {
    final List<Report> reports = dreams.history(board);
    final List<DreamReviewDbo> decisions = reports.stream().flatMap(run -> run.history().stream())
        .filter(row -> row.decided().isPresent())
        .filter(item -> item.state() == State.AUTOMATIC || item.state() == State.ACCEPTED
            || item.result().filter(value -> value == DreamReviewDbo.Result.SAVED).isPresent())
        .sorted(Comparator.comparing((DreamReviewDbo row) -> row.decided().orElseThrow())
            .reversed()).toList();
    final Map<UUID, DreamReviewDbo> approvals = new LinkedHashMap<>();
    decisions.forEach(row -> approvals.putIfAbsent(row.entry(), row));
    page.addObject("approvals", approvals).addObject("hasDreams", !reports.isEmpty())
        .addObject("dreamCount", reports.stream().flatMap(run -> run.reviews().stream())
            .filter(DreamReviewDbo::open).count());
    if (tab.equals("proposals") || tab.equals("history")) {
      final List<String> categories = knowledge.forBoard(board).listCategories();
      page.addObject("reports", tab.equals("history") ? reports
          : reports.stream().filter(run -> !run.groups().isEmpty()).toList())
          .addObject("categories", categories)
          .addObject("settingsToken", page.getModel().get("token"))
          .addObject("instructions", knowledge.forBoard(board).categoryInstructions(categories)
              .stream().collect(Collectors.toMap(CategoryInstructionsDbo::category,
                  Function.identity())))
          .addObject("reasons", Dismissal.values())
          .addObject("publishing", dreams.publishing(board));
    }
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
