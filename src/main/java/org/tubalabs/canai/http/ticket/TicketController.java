package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.TicketPauses;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.actions.TicketActionManager;
import org.tubalabs.canai.board.ticket.actions.TicketActionState;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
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
  private final TicketDetailPage page;
  private final TicketWorkReports reports;
  private final TicketPauses pauses;

  @GetMapping
  ModelAndView view(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      @RequestParam(defaultValue = "0") int item, HttpSession session) throws IOException {
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo board = findBoard(id);
    final TicketId key = parseTicketId(ticketId);
    final TicketGitRepoStorage view = tickets.display(board);
    if (view.historyLoading(key)) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "History is loading");
    }
    final Optional<TicketId> candidate = view.releases().active()
        .map(release -> release.id())
        .filter(release -> view.releases().historicalMember(release, key).isPresent());
    if (candidate.isPresent()) {
      return new ModelAndView("redirect:/r/{id}/tickets/" + candidate.get().value()
          + "/candidate#" + key.value());
    }
    final ModelAndView result = page.view(board, session, view, key);
    if (view.metadata(key).type() == TicketType.SEQUENTIAL) {
      final TicketGitRepoStorage live = tickets.forBoard(board);
      final SubtaskPage list = live.readSnapshot(key,
          () -> SubtaskPage.read(live.subtasks(), key, item));
      result.addObject("subtaskPage", list)
          .addObject("itemFailure", list.state().failure().filter(idValue -> view.blocker(key)
              .filter(blocker -> blocker.reference().equals(idValue)).isPresent()).isPresent());
    }
    return result;
  }

  @GetMapping("/see")
  ModelAndView references(@PathVariable String id, @PathVariable String ticketId,
      HttpSession session) throws IOException {
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo board = findBoard(id);
    final TicketGitRepoStorage store = tickets.display(board);
    final TicketId key = parseTicketId(ticketId);
    if (store.historyLoading(key)) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "History is loading");
    }
    final TicketDbo ticket = store.tickets().find(key)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    final List<String> see = SeeFields.selected(store, key);
    final ModelAndView view = new ModelAndView("board/ticket/see").addObject("board", board)
        .addObject("editorTicket", ticket).addObject("originalSee", see)
        .addObject("ticketToken", FormToken.forSession(session));
    SeeFields.populate(view, store, see);
    return view;
  }

  @PostMapping("/see")
  String saveReferences(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam(defaultValue = "") List<String> originalSee,
      @RequestParam(defaultValue = "") List<String> see,
      @RequestParam(defaultValue = "") String ticketToken, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, ticketToken, "Reopen the ticket.");
    if (!startup.ready()) {
      return "redirect:/setup";
    }
    final TicketGitRepoStorage store = tickets.forBoard(findBoard(id));
    try {
      store.references().replace(parseTicketId(ticketId),
          originalSee.stream().map(TicketId::new).toList(),
          see.stream().map(TicketId::new).toList());
      redirect.addFlashAttribute("ticketSaved", true);
    } catch (final TicketOptimisticLockingException | IllegalArgumentException e) {
      redirect.addFlashAttribute("ticketActionError", e.getMessage());
    }
    return "redirect:/r/{id}/tickets/{ticketId}";
  }

  @GetMapping("/subtask-images/{imageId}")
  ResponseEntity<byte[]> verificationImage(@PathVariable("id") String id,
      @PathVariable("ticketId") String ticketId, @PathVariable("imageId") String imageId,
      @RequestParam(defaultValue = "false") boolean thumbnail) throws IOException {
    if (!startup.ready()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }
    final TicketGitRepoStorage store = tickets.forBoard(findBoard(id));
    try {
      final byte[] png = store.subtasks().images().png(parseTicketId(ticketId),
          TicketFields.uuid(imageId), thumbnail);
      return ResponseEntity.ok().cacheControl(CacheControl.noStore())
          .contentType(MediaType.IMAGE_PNG).body(png);
    } catch (final IllegalArgumentException | NoSuchElementException | TicketStorageException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Screenshot unavailable", e);
    }
  }

  @GetMapping("/report-images/{imageId}")
  ResponseEntity<byte[]> screenshot(@PathVariable("id") String id,
      @PathVariable("ticketId") String ticketId, @PathVariable("imageId") String imageId)
      throws IOException {
    if (!startup.ready()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }
    final TicketGitRepoStorage store = tickets.forBoard(findBoard(id));
    try {
      final byte[] png = reports.image(store, parseTicketId(ticketId), TicketFields.uuid(imageId));
      return ResponseEntity.ok().cacheControl(CacheControl.noStore())
          .contentType(MediaType.IMAGE_PNG).body(png);
    } catch (final IllegalArgumentException | NoSuchElementException | TicketStorageException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Screenshot unavailable", e);
    }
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

  @PostMapping("/run/{action:pause|resume}")
  String control(@PathVariable String id, @PathVariable String ticketId,
      @PathVariable String action, @RequestParam long version, @RequestParam UUID exchange,
      @RequestParam String from,
      @RequestParam(name = "ticketToken", defaultValue = "") String token,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before changing its run.");
    if (!startup.ready()) {
      return "redirect:/setup";
    }
    final TicketId key = parseTicketId(ticketId);
    final TicketGitRepoStorage store = tickets.forBoard(findBoard(id));
    try {
      if (action.equals("resume")) {
        store.resumePaused(key, version, exchange);
      } else {
        final TicketDbo ticket = store.tickets().find(key).orElseThrow();
        if (ticket.version() != version || ticket.status() != TicketStatus.RUNNING) {
          throw new TicketOptimisticLockingException("The ticket changed.");
        }
        pauses.request(id, key, exchange);
      }
    } catch (final TicketOptimisticLockingException | NoSuchElementException stale) {
      redirect.addFlashAttribute("ticketActionError",
          "The run changed or is still stopping. Check the ticket before trying again.");
    } catch (final RuntimeException unavailable) {
      log.warn("Could not confirm {} for {}", action, key, unavailable);
      redirect.addFlashAttribute("ticketActionError",
          "Could not confirm the change. Check the ticket before trying again.");
    }
    // The live board follows shutdown through to Resume, even when the agent takes time to exit.
    return "detail".equals(from) && action.equals("resume")
        ? "redirect:/r/{id}/tickets/{ticketId}" : "redirect:/r/{id}/";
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
