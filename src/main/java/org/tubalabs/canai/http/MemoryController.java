package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.memories.MemoryReview;
import org.tubalabs.canai.board.memories.MemoryReview.Mode;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.tools.PortableFilename;

@Controller
@RequestMapping("/r/{id}/memories")
@RequiredArgsConstructor
@Slf4j
class MemoryController {
  private final BoardBaseService boards;
  private final BoardMemoryManager memories;
  private final MemoryPage page;

  @GetMapping
  ModelAndView saved(@PathVariable("id") String id, HttpSession session,
      @RequestParam(name = "memory", defaultValue = "") String filename) throws IOException {
    if (!filename.isEmpty() && !PortableFilename.valid(filename)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a saved memory.");
    }
    return page.saved(board(id), session, filename);
  }

  @GetMapping("/proposals")
  ModelAndView proposed(@PathVariable("id") String id, HttpSession session) throws IOException {
    return page.proposed(board(id), session);
  }

  @GetMapping("/history")
  ModelAndView history(@PathVariable("id") String id, HttpSession session) throws IOException {
    return page.history(board(id), session);
  }

  @PostMapping
  ModelAndView save(@PathVariable("id") String id, HttpSession session, RedirectAttributes redirect,
      @RequestParam("token") String token, @RequestParam("memory") String filename,
      @RequestParam("revision") String revision, @RequestParam("categories") String categories,
      @RequestParam("body") String body) throws IOException {
    FormToken.require(session, token, "Reopen Memories.");
    if (revision.isEmpty() || !PortableFilename.valid(filename)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Reopen the saved memory.");
    }
    final BoardBaseDbo board = board(id);
    try {
      final MemoryForm form = new MemoryForm(filename, categories, body);
      memories.forBoard(board).saveReviewed(form.draft(), revision);
    } catch (final MemoryReviewConflict e) {
      return savedError(board, session, filename, categories, body, HttpStatus.CONFLICT,
          e.getMessage());
    } catch (final IllegalArgumentException e) {
      return savedError(board, session, filename, categories, body, HttpStatus.BAD_REQUEST,
          e.getMessage());
    } catch (final UncheckedIOException e) {
      log.error("Could not save memory on board {}", id, e);
      return savedError(board, session, filename, categories, body,
          HttpStatus.INTERNAL_SERVER_ERROR, "Could not save the memory.");
    }
    redirect.addAttribute("memory", filename);
    redirect.addFlashAttribute("memoryNotice", "Memory saved.");
    return new ModelAndView("redirect:/r/{id}/memories");
  }

  @PostMapping("/proposals/{proposal}/accept")
  ModelAndView accept(@PathVariable("id") String id, @PathVariable("proposal") UUID proposal,
      HttpSession session, RedirectAttributes redirect, @RequestParam("token") String token,
      @RequestParam("ticket") Optional<TicketId> ticket,
      @RequestParam("revision") String revision,
      @RequestParam(name = "mode", defaultValue = "NEW") Mode mode,
      @RequestParam(name = "body", defaultValue = "") String body,
      @RequestParam(name = "applyCategories", defaultValue = "false") boolean applyCategories)
      throws IOException {
    FormToken.require(session, token, "Reopen the memory proposal.");
    final BoardBaseDbo board = board(id);
    try {
      memories.suggestionsForBoard(board).accept(proposal, ticket, revision,
          new MemoryReview.Edit(mode, body, applyCategories));
    } catch (final MemoryReviewConflict e) {
      if (ticket.isPresent()) {
        return inlineError(redirect, ticket, proposal, mode, body, e.getMessage());
      }
      final ModelAndView view = proposalError(board, session, HttpStatus.CONFLICT, e.getMessage());
      if ((mode == Mode.MERGE || mode == Mode.NEW)
          && view.getModel().get("review") instanceof MemoryReview review
          && review.suggestion().id().equals(proposal)) {
        view.addObject("body", body).addObject("mode", review.saved().isPresent()
            ? Mode.MERGE : Mode.NEW);
      }
      return view;
    } catch (final IllegalArgumentException e) {
      if (ticket.isPresent()) {
        return inlineError(redirect, ticket, proposal, mode, body, e.getMessage());
      }
      return proposalError(board, session, HttpStatus.BAD_REQUEST, e.getMessage())
          .addObject("body", body).addObject("mode", mode);
    } catch (final IOException | UncheckedIOException e) {
      log.error("Could not accept memory proposal on board {}", id, e);
      if (ticket.isPresent()) {
        return inlineError(redirect, ticket, proposal, mode, body,
            "Could not save the memory proposal.");
      }
      return proposalError(board, session, HttpStatus.INTERNAL_SERVER_ERROR,
          "Could not save the memory proposal.");
    }
    redirect.addFlashAttribute("memoryNotice", "Memory accepted.");
    return returnToReview(ticket);
  }

  @PostMapping("/proposals/{proposal}/reject")
  ModelAndView reject(@PathVariable("id") String id, @PathVariable("proposal") UUID proposal,
      HttpSession session, RedirectAttributes redirect, @RequestParam("token") String token,
      @RequestParam("ticket") Optional<TicketId> ticket)
      throws IOException {
    FormToken.require(session, token, "Reopen the memory proposal.");
    final BoardBaseDbo board = board(id);
    try {
      memories.suggestionsForBoard(board).reject(proposal, ticket);
    } catch (final MemoryReviewConflict e) {
      if (ticket.isPresent()) {
        redirect.addFlashAttribute("memoryError", e.getMessage());
        return returnToReview(ticket);
      }
      return proposalError(board, session, HttpStatus.CONFLICT, e.getMessage());
    }
    redirect.addFlashAttribute("memoryNotice", "Proposal rejected.");
    return returnToReview(ticket);
  }

  private static ModelAndView inlineError(RedirectAttributes redirect, Optional<TicketId> ticket,
      UUID proposal, Mode mode, String body, String message) {
    redirect.addFlashAttribute("memoryError", message);
    if (mode == Mode.MERGE || mode == Mode.NEW) {
      redirect.addFlashAttribute("draftProposal", proposal);
      redirect.addFlashAttribute("draftBody", body);
    }
    return returnToReview(ticket);
  }

  private static ModelAndView returnToReview(Optional<TicketId> ticket) {
    return new ModelAndView(ticket.map(key -> "redirect:/r/{id}/tickets/" + key.value()
        + "#memory-proposals").orElse("redirect:/r/{id}/memories/proposals"));
  }

  private ModelAndView savedError(BoardBaseDbo board, HttpSession session, String filename,
      String categories, String body, HttpStatus status, String message) throws IOException {
    final ModelAndView view = page.saved(board, session, filename);
    view.setStatus(status);
    return view.addObject("categories", categories).addObject("body", body)
        .addObject("memoryError", message);
  }

  private ModelAndView proposalError(BoardBaseDbo board, HttpSession session, HttpStatus status,
      String message) throws IOException {
    final ModelAndView view = page.proposed(board, session);
    view.setStatus(status);
    return view.addObject("memoryError", message);
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }
}
