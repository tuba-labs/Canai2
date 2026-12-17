package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestResponseService;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequiredArgsConstructor
@Slf4j
class ManualTestApprovalController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final StartupChecks startup;

  @PostMapping("/r/{id}/tickets/approve-all")
  String approve(@PathVariable String id, @RequestParam(required = false) List<String> selected,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      Principal user, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the board before approving tests.");
    if (!startup.ready()) {
      return "redirect:/setup";
    }
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    if (selected == null || selected.isEmpty()) {
      return "redirect:/r/{id}/";
    }
    final List<Selection> checks = selected.stream().map(Selection::parse).distinct().toList();
    final String tester = user == null ? "Local user" : user.getName();
    final TicketTestResponseService responses = tickets.forBoard(board).testResponses();
    final List<String> issues = new ArrayList<>();
    for (final Selection check : checks) {
      try {
        if (!responses.approveUnanswered(check.ticket(), check.iteration(), tester)) {
          issues.add(check.ticket() + " needs individual review of its goals.");
        }
      } catch (final TicketOptimisticLockingException | NoSuchElementException e) {
        issues.add(check.ticket() + " changed and was skipped.");
      } catch (final TicketStorageException e) {
        log.error("Could not approve tests for {} on board {}", check.ticket(), id, e);
        issues.add("Could not save results for " + check.ticket() + ". See Problems.");
      }
    }
    if (!issues.isEmpty()) {
      redirect.addFlashAttribute("ticketActionError", String.join(" ", issues));
    }
    return "redirect:/r/{id}/";
  }

  private record Selection(TicketId ticket, int iteration) {
    static Selection parse(String value) {
      final String[] parts = value.split(":", 2);
      try {
        final int iteration = parts.length == 2 ? Integer.parseInt(parts[1]) : 0;
        if (iteration < 1) {
          throw new IllegalArgumentException("Expected a positive testing iteration.");
        }
        return new Selection(new TicketId(parts[0]), iteration);
      } catch (final IllegalArgumentException e) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid test selection", e);
      }
    }
  }
}
