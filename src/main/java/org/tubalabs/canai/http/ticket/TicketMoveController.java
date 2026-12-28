package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.List;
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
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.persistence.TicketMoves;
import org.tubalabs.canai.board.ticket.persistence.TicketMoves.Review;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequestMapping("/r/{id}/tickets/{ticketId}/move")
@RequiredArgsConstructor
@Slf4j
class TicketMoveController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final BoardActivity activity;
  private final StartupChecks startup;

  @GetMapping
  ModelAndView confirm(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam(defaultValue = "board") String from, HttpSession session) throws IOException {
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    return page(board(id), TicketController.parseTicketId(ticketId), session, from, "",
        HttpStatus.OK, null);
  }

  @PostMapping
  ModelAndView move(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam long version, @RequestParam long sequence,
      @RequestParam(defaultValue = "") String destination,
      @RequestParam(defaultValue = "board") String from,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session)
      throws IOException {
    FormToken.require(session, token, "Reopen Move ticket.");
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo source = board(id);
    final TicketId key = TicketController.parseTicketId(ticketId);
    final Optional<BoardBaseDbo> selected = boards.find(destination)
        .filter(other -> !other.id().equals(source.id()));
    if (selected.isEmpty()) {
      return page(source, key, session, from, destination, HttpStatus.BAD_REQUEST,
          "Choose another registered board.");
    }
    final BoardBaseDbo target = selected.orElseThrow();
    final TicketMoves moves = tickets.forBoard(source).moves();
    try {
      moves.move(key, version, sequence, tickets.forBoard(target).moves());
    } catch (final NoSuchElementException e) {
      throw missing(e);
    } catch (final TicketOptimisticLockingException e) {
      return page(source, key, session, from, destination, HttpStatus.CONFLICT, e.getMessage());
    } catch (final IOException | TicketStorageException e) {
      log.warn("Could not move ticket {} from {} to {}", key, id, target.id(), e);
      return page(source, key, session, from, destination, HttpStatus.CONFLICT,
          "Could not move the ticket. Check board storage and Problems before retrying.");
    }
    activity.written(source.id());
    activity.written(target.id());
    return new ModelAndView("redirect:/r/" + target.id() + "/tickets/" + key.value());
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }

  private ModelAndView page(BoardBaseDbo board, TicketId key, HttpSession session, String from,
      String selected, HttpStatus status, String error) throws IOException {
    final Review review;
    try {
      review = tickets.forBoard(board).moves().inspect(key);
    } catch (final NoSuchElementException e) {
      throw missing(e);
    }
    final List<BoardBaseDbo> destinations = boards.list().stream()
        .filter(other -> !other.id().equals(board.id())).toList();
    return new ModelAndView("board/ticket/move", status)
        .addObject("board", board)
        .addObject("ticket", review.ticket())
        .addObject("sequence", review.sequence())
        .addObject("blocker", review.blocker().orElse(null))
        .addObject("destinations", destinations)
        .addObject("selected", selected)
        .addObject("moveError", error)
        .addObject("fromDetail", "detail".equals(from))
        .addObject("ticketToken", FormToken.forSession(session));
  }

  private static ResponseStatusException missing(NoSuchElementException cause) {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown ticket", cause);
  }
}
