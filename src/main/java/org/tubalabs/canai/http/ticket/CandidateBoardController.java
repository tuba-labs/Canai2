package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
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
import org.tubalabs.canai.app.ticket.execution.CandidateRegression;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.CandidateTests;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.release.CandidateBoard;
import org.tubalabs.canai.board.ticket.release.CandidateBoard.Mode;
import org.tubalabs.canai.board.ticket.release.CandidateBoard.Scope;
import org.tubalabs.canai.board.ticket.release.CandidateEventDbo.Kind;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.git.GitCheckoutException;

@Controller
@RequiredArgsConstructor
@RequestMapping("/r/{id}/tickets/{ticketId}/candidate")
class CandidateBoardController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final CandidateRegression regression;

  @GetMapping
  ModelAndView view(@PathVariable String id, @PathVariable String ticketId, HttpSession session)
      throws IOException {
    final BoardBaseDbo board = board(id);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId key = TicketController.parseTicketId(ticketId);
    if (store.tickets().find(key).flatMap(ticket -> ticket.releaseCandidate()).isEmpty()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    final CandidateTests tests = store.candidateTests();
    tests.resumeLegacy(key);
    final CandidateBoard rc = tests.view(key);
    final boolean open = rc.ticket().ticketSubState()
        .filter(step -> step == TicketStatus.RUNNING.substate().AWAITING_ACCEPTANCE).isPresent();
    return new ModelAndView("board/candidate").addObject("board", board).addObject("rc", rc)
        .addObject("gitLinks", TicketGitLinks.from(board.gitPath()))
        .addObject("ticketToken", FormToken.forSession(session))
        .addObject("editable", open && !tests.running() && rc.decision().isEmpty())
        .addObject("running", tests.running() && open)
        .addObject("files", store.attachments().list(key))
        .addObject("decision", rc.decision().orElse(null));
  }

  @PostMapping
  String record(@PathVariable String id, @PathVariable String ticketId, HttpSession session,
      @RequestParam String ticketToken, @RequestParam long version, @RequestParam int sequence,
      @RequestParam String command, @RequestParam Optional<String> member,
      @RequestParam Optional<UUID> goal, @RequestParam(defaultValue = "") String comment,
      @RequestParam(defaultValue = "") String commit, @RequestParam Optional<Scope> scope,
      @RequestParam Optional<Mode> mode, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, ticketToken, "Reload the release candidate.");
    final BoardBaseDbo board = board(id);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId key = TicketController.parseTicketId(ticketId);
    final Optional<TicketId> selected = member.filter(value -> !value.isBlank())
        .map(TicketController::parseTicketId);
    try {
      switch (command) {
        case "APPROVE", "REJECT" -> store.releases().decide(key, version,
            command.equals("APPROVE"), commit, "", sequence, comment);
        case "AI" -> regression.test(board, store.candidateTests(), key, version, sequence,
            selected, mode.orElseThrow(), scope.orElseThrow());
        case "PASS", "FAIL", "BLOCKED", "ACCEPT_AI" -> store.candidateTests()
            .human(key, version, sequence, selected, goal, Kind.valueOf(command), comment);
        default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
      }
    } catch (final TicketOptimisticLockingException e) {
      redirect.addFlashAttribute("candidateError", e.getMessage());
    } catch (final AgentException | GitCheckoutException e) {
      redirect.addFlashAttribute("candidateError",
          "Could not verify the candidate. Check the engine and checkout before retrying.");
    }
    return "redirect:/r/{id}/tickets/{ticketId}/candidate";
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }
}
