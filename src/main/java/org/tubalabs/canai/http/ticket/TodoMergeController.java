package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.combine.MergeReview;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.persistence.TodoMerges;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequiredArgsConstructor
class TodoMergeController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final StartupChecks startup;

  @PostMapping("/r/{id}/tickets/merge/review")
  ModelAndView review(@PathVariable String id, @RequestParam TicketType mode,
      @RequestParam List<String> selected, @RequestParam(defaultValue = "") String ticketToken,
      HttpSession session) throws IOException {
    FormToken.require(session, ticketToken, "Reload the board before merging.");
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo board = board(id);
    final TodoMerges merges = tickets.forBoard(board).todoMerges();
    final ModelAndView page = new ModelAndView("board/ticket/merge").addObject("board", board);
    try {
      final MergeReview review = merges.review(mode, selection(selected));
      return page.addObject("review", review).addObject("selected", selected)
          .addObject("revision", merges.revision(review)).addObject("ticketToken", ticketToken)
          .addObject("titleLimit", TicketFields.TITLE_MAX_LENGTH);
    } catch (final TicketOptimisticLockingException | IllegalArgumentException e) {
      return page.addObject("error", e.getMessage());
    } catch (final TicketStorageException | NoSuchElementException e) {
      return page.addObject("error", "Check the board for changed or unavailable tickets.");
    }
  }

  @PostMapping("/r/{id}/tickets/merge")
  ModelAndView confirm(@PathVariable String id, @RequestParam TicketType mode,
      @RequestParam List<String> selected, @RequestParam String revision,
      @RequestParam List<String> order, @RequestParam String title, @RequestParam int design,
      @RequestParam int implementation, @RequestParam(defaultValue = "") String ticketToken,
      HttpSession session, Principal user) throws IOException {
    FormToken.require(session, ticketToken, "Reload the board before merging.");
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final TodoMerges merges = tickets.forBoard(board(id)).todoMerges();
    try {
      final TicketId replacement = merges.confirm(mode, selection(selected), revision,
          order.stream().map(TicketId::new).toList(), title.strip(), design, implementation,
          user == null ? "System" : user.getName());
      return new ModelAndView("redirect:/r/{id}/tickets/" + replacement);
    } catch (final IllegalArgumentException | TicketOptimisticLockingException e) {
      return failure(e.getMessage());
    } catch (final NoSuchElementException e) {
      return failure("A ticket is no longer available. Review the board again.");
    } catch (final TicketStorageException | IOException e) {
      return failure("Could not confirm the merge. Check the board and Problems before retrying.");
    }
  }

  private static ModelAndView failure(String message) {
    final ModelAndView result = new ModelAndView("board/ticket/merge :: error");
    result.setStatus(HttpStatus.CONFLICT);
    return result.addObject("error", message);
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }

  private static Map<TicketId, Long> selection(List<String> selected) {
    final Map<TicketId, Long> versions = new LinkedHashMap<>();
    TodoSelection.parse(selected).forEach(item -> versions.put(item.id(), item.version()));
    return versions;
  }
}
