package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.BoardBaseDbo;
import org.tubalabs.canai.app.BoardBaseService;
import org.tubalabs.canai.app.BoardTicketManager;
import org.tubalabs.canai.app.StartupChecks;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.actions.TicketActionManager;
import org.tubalabs.canai.board.ticket.actions.TicketActionState;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequestMapping("/r/{id}/tickets/{ticketId}")
@RequiredArgsConstructor
@Slf4j
class TicketController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final StartupChecks startup;
  private final TicketActionManager actions;
  private final TicketRegistrationPage page;

  @GetMapping
  ModelAndView view(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      HttpSession session) throws IOException {
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo board = findBoard(id);
    final TicketId key = parseTicketId(ticketId);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo ticket = store.tickets().find(key)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown ticket"));
    final ModelAndView view = page.existing(board, session, ticket, store.children(key));
    try {
      store.input().current(key).ifPresent(round -> {
        view.addObject("inputQuestions", store.inputQuestions().list(key, round.id()));
        view.addObject("pendingInput", round);
      });
    } catch (final TicketDataException e) {
      view.addObject("ticketActionError", "The interview could not be read. See Problems.");
    }
    return view;
  }

  @PostMapping("/input/{roundId}")
  String answer(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      @PathVariable("roundId") String roundId, @RequestParam("version") long version,
      @RequestParam MultiValueMap<String, String> fields,
      @RequestParam(name = "ticketToken", defaultValue = "") String token,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before answering.");
    if (!startup.ready()) {
      return "redirect:/setup";
    }
    final BoardBaseDbo board = findBoard(id);
    try {
      final UUID round = TicketFields.uuid(roundId);
      new TicketInputForm(fields).submit(tickets.forBoard(board).input(),
          parseTicketId(ticketId), version, round);
    } catch (final TicketOptimisticLockingException e) {
      redirect.addFlashAttribute("ticketActionError", "The interview changed. Review the ticket.");
    } catch (final IllegalArgumentException e) {
      redirect.addFlashAttribute("ticketActionError", "Enter one answer for each question.");
    } catch (final IOException | TicketStorageException e) {
      log.error("Could not save the answer for ticket {} on board {}", ticketId, id, e);
      redirect.addFlashAttribute("ticketActionError", "Could not save your answer.");
    }
    return "redirect:/r/{id}/tickets/{ticketId}#ticket-input";
  }

  @PostMapping("/actions/{action}")
  String execute(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      @PathVariable("action") String action, @RequestParam("version") long version,
      @RequestParam("status") String status, @RequestParam(defaultValue = "") String substate,
      @RequestParam("responseVersion") int responseVersion,
      @RequestParam("priority") TicketPriority priority, @RequestParam("ready") boolean ready,
      @RequestParam("value") String value, @RequestParam(defaultValue = "") String from,
      @RequestParam(name = "ticketToken", defaultValue = "") String token,
      HttpSession session, RedirectAttributes redirect)
      throws IOException {
    FormToken.require(session, token, "Reload the ticket before making changes.");
    if (!startup.ready()) {
      return "redirect:/setup";
    }
    final BoardBaseDbo board = findBoard(id);
    final TicketId key = parseTicketId(ticketId);
    try {
      final TicketActionState shown = new TicketActionState(version, TicketStatus.valueOf(status),
          substate.isEmpty() ? Optional.empty() : Optional.of(TicketSubState.valueOf(substate)),
          responseVersion, priority, ready);
      actions.execute(tickets.forBoard(board).tickets(), key, action, shown, value);
    } catch (final TicketOptimisticLockingException e) {
      redirect.addFlashAttribute("ticketActionError",
          "The ticket changed before your update could be saved. Review it and try again.");
    } catch (final IllegalArgumentException e) {
      redirect.addFlashAttribute("ticketActionError", "The requested ticket change is invalid.");
    } catch (final IOException | TicketStorageException e) {
      log.error("Could not apply {} to ticket {} on board {}", action, key, id, e);
      redirect.addFlashAttribute("ticketActionError", "Could not save the ticket change.");
    }
    return "detail".equals(from) ? "redirect:/r/{id}/tickets/{ticketId}" : "redirect:/r/{id}/";
  }

  private BoardBaseDbo findBoard(String id) throws IOException {
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }

  static TicketId parseTicketId(String id) {
    try {
      return new TicketId(id);
    } catch (final IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown ticket", e);
    }
  }
}
