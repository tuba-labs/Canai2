package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.NoSuchElementException;
import java.util.Optional;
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
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.BoardTicketDeletion;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.persistence.FileTicketDeletion.Confirmation;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequestMapping("/r/{id}/tickets/{ticketId}/delete")
@RequiredArgsConstructor
@Slf4j
class TicketDeletionController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final StartupChecks startup;
  private final BoardTicketDeletion deletion;

  @GetMapping
  ModelAndView confirm(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam(defaultValue = "board") String from, HttpSession session) throws IOException {
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo board = board(id);
    final TicketId key = TicketController.parseTicketId(ticketId);
    try {
      return page(board, session, deletion.inspect(board, tickets.forBoard(board), key), from,
          HttpStatus.OK);
    } catch (final NoSuchElementException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown ticket", e);
    }
  }

  @PostMapping
  ModelAndView delete(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam long version, @RequestParam(defaultValue = "board") String from,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reopen the delete confirmation.");
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo board = board(id);
    final TicketId key = TicketController.parseTicketId(ticketId);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    try {
      deletion.delete(board, store, key, version);
    } catch (final TicketOptimisticLockingException e) {
      return page(board, session, conflict(store, key, e.getMessage()), from, HttpStatus.CONFLICT);
    } catch (final NoSuchElementException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown ticket", e);
    } catch (final TicketStorageException e) {
      log.error("Could not finish deleting ticket {} on board {}", key, id, e);
      redirect.addFlashAttribute("ticketActionError",
          "Could not finish deleting the ticket. Check Problems.");
    }
    return new ModelAndView("redirect:/r/{id}/");
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }

  private static Confirmation conflict(TicketGitRepoStorage store, TicketId key, String message) {
    try {
      return new Confirmation(store.metadata(key), Optional.of(message));
    } catch (final NoSuchElementException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown ticket", e);
    }
  }

  private static ModelAndView page(BoardBaseDbo board, HttpSession session,
      Confirmation confirmation, String from, HttpStatus status) {
    return new ModelAndView("board/ticket/delete", status)
        .addObject("board", board)
        .addObject("ticket", confirmation.ticket())
        .addObject("blocker", confirmation.blocker().orElse(null))
        .addObject("fromDetail", "detail".equals(from))
        .addObject("ticketToken", FormToken.forSession(session));
  }
}
