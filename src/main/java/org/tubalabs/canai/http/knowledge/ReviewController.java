package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.memories.EntryDecision;
import org.tubalabs.canai.board.memories.MemoryReview.Edit;
import org.tubalabs.canai.board.memories.MemoryReview.Mode;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.http.FormError;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequestMapping("/r/{id}/knowledge")
@RequiredArgsConstructor
@Slf4j
class ReviewController {
  private final KnowledgePage page;
  private final ReviewPage reviews;
  private final BoardMemoryManager knowledge;
  private final BoardTicketManager tickets;

  @GetMapping("/proposals")
  ModelAndView proposed(@PathVariable("id") String id, HttpSession session) throws IOException {
    return page.view(page.board(id), session, "proposals");
  }

  @GetMapping("/history")
  ModelAndView history(@PathVariable("id") String id, HttpSession session) throws IOException {
    return reviews.history(page.board(id), session);
  }

  @PostMapping("/proposals/{proposal}/{action:accept|lesson|reject|remove|replace|create}")
  ModelAndView review(@PathVariable("id") String id, @PathVariable("proposal") UUID proposal,
      @PathVariable("action") String action, HttpSession session, RedirectAttributes redirect,
      @RequestHeader(name = "X-Canai-Form", defaultValue = "") String guarded,
      @RequestParam("token") String token, @RequestParam("ticket") Optional<TicketId> ticket,
      @RequestParam(name = "revision", defaultValue = "") String revision,
      @RequestParam(name = "mode", defaultValue = "NEW") Mode mode,
      @RequestParam(name = "body", defaultValue = "") String body,
      @RequestParam(name = "applyCategories", defaultValue = "false") boolean applyCategories)
      throws IOException {
    FormToken.require(session, token, "Reopen the Product knowledge suggestion.");
    final BoardBaseDbo board = page.board(id);
    final Edit edit = new Edit(mode, body, applyCategories);
    final String destination = ticket.map(key -> "redirect:/r/{id}/tickets/" + key.value()
        + "#memory-proposals").orElse("redirect:/r/{id}/knowledge/proposals");
    final HttpStatus status;
    final String message;
    try {
      final MemorySuggestionService suggestions = knowledge.suggestionsForBoard(board);
      if (action.equals("accept")) {
        suggestions.accept(proposal, ticket, revision, edit);
        redirect.addFlashAttribute("knowledgeNotice", "Entry accepted.");
      } else if (action.equals("lesson")) {
        suggestions.acceptAsLesson(proposal, ticket, revision, edit);
        redirect.addFlashAttribute("knowledgeNotice", "Accepted as a Lesson.");
      } else if (action.equals("reject")) {
        suggestions.reject(proposal, ticket);
        redirect.addFlashAttribute("knowledgeNotice", "Suggestion rejected.");
      } else {
        knowledge.requireEnabled(board);
        final EntryDecision.Action operation = EntryDecision.Action.valueOf(
            action.toUpperCase(Locale.ROOT));
        suggestions.decide(new EntryDecision(proposal, operation, revision, ticket,
            Optional.empty()), tickets.forBoard(board));
        redirect.addFlashAttribute("knowledgeNotice", action.equals("remove")
            ? "Entry removed." : "Entry saved.");
      }
      return new ModelAndView(destination);
    } catch (final MemoryReviewConflict e) {
      status = HttpStatus.CONFLICT;
      message = e.getMessage();
    } catch (final IllegalArgumentException e) {
      if ("1".equals(guarded)) {
        return FormError.invalid(e);
      }
      status = HttpStatus.BAD_REQUEST;
      message = e.getMessage();
    } catch (final IOException | UncheckedIOException e) {
      log.error("Could not record Product knowledge review on board {}", id, e);
      status = HttpStatus.INTERNAL_SERVER_ERROR;
      message = "Could not confirm this review. Check the latest history before retrying.";
    }
    if ("1".equals(guarded)) {
      return FormError.fragment(status, message);
    }
    if (ticket.isPresent()) {
      redirect.addFlashAttribute("knowledgeError", message);
      redirect.addFlashAttribute("draftProposal", proposal);
      redirect.addFlashAttribute("draftEdit", edit);
      return new ModelAndView(destination);
    }
    return KnowledgePage.error(page.view(board, session, "proposals"), status, message)
        .addObject("draftProposal", proposal).addObject("draftEdit", edit);
  }
}
