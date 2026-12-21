package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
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
import org.tubalabs.canai.app.ticket.execution.BoardTicketDeletion;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.actions.TicketActionManager;
import org.tubalabs.canai.board.ticket.actions.TicketActionState;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.http.YoloAccess;

@Controller
@RequiredArgsConstructor
@Slf4j
class TodoActionController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final StartupChecks startup;
  private final TicketActionManager actions;
  private final BoardTicketDeletion deletion;
  private final YoloAccess access;

  @PostMapping("/r/{id}/tickets/todo-actions")
  String apply(@PathVariable String id, @RequestParam Action action,
      @RequestParam(required = false) List<String> selected,
      @RequestParam(name = "ticketToken", defaultValue = "") String token,
      HttpServletRequest request, HttpSession session, RedirectAttributes redirect)
      throws IOException {
    FormToken.require(session, token, "Reload the board before changing tickets.");
    if (!startup.ready()) {
      return "redirect:/setup";
    }
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    if (selected == null || selected.isEmpty()) {
      return "redirect:/r/{id}/";
    }
    final List<TodoSelection> checks = TodoSelection.parse(selected);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    if (checks.stream().anyMatch(check -> store.isYolo(check.id()))) {
      access.require(request, board);
    }
    final List<String> issues = new ArrayList<>();
    for (final TodoSelection check : checks) {
      try {
        if (action == Action.DELETE) {
          deletion.delete(board, store, check.id(), check.version());
        } else {
          setReady(store, check, action == Action.READY);
        }
      } catch (final TicketOptimisticLockingException e) {
        issues.add(check.id() + " skipped. " + e.getMessage());
      } catch (final NoSuchElementException e) {
        issues.add(check.id() + " is no longer available.");
      } catch (final TicketStorageException e) {
        log.error("Could not apply {} to {} on board {}", action, check.id(), id, e);
        issues.add("Could not update " + check.id() + ". Check Problems.");
      }
    }
    if (!issues.isEmpty()) {
      redirect.addFlashAttribute("ticketActionError", String.join(" ", issues));
    }
    return "redirect:/r/{id}/";
  }

  private void setReady(TicketGitRepoStorage store, TodoSelection check, boolean ready) {
    final TicketMetadata ticket = store.metadata(check.id());
    if (ticket.status() != TicketStatus.TODO || ticket.version() != check.version()) {
      throw new TicketOptimisticLockingException("The ticket changed. Review it and try again.");
    }
    if (!actions.isEnabled("ready", ticket)) {
      throw new TicketOptimisticLockingException("This ticket does not support Ready.");
    }
    final TicketActionState shown = new TicketActionState(ticket.version(), ticket.status(),
        ticket.ticketSubState(), ticket.responseVersion(), ticket.priority(), ticket.ready());
    actions.execute(store.tickets(), check.id(), "ready", shown, Boolean.toString(ready));
  }

  enum Action {
    READY, UNREADY, DELETE
  }
}
