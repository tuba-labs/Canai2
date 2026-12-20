package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardReadiness;
import org.tubalabs.canai.app.board.data.BoardTicketProblems;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.delivery.NotificationProblems;
import org.tubalabs.canai.app.settings.BoardMcpInstallation.Status;
import org.tubalabs.canai.app.settings.BoardMcpStatus;
import org.tubalabs.canai.app.settings.HookProblems;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.integration.git.GitMcpInstallation.State;

@Controller
@RequiredArgsConstructor
class BoardProblemsController {
  private final BoardBaseService boards;
  private final StartupChecks startup;
  private final BoardTicketProblems tickets;
  private final HookProblems hooks;
  private final BoardReadiness readiness;
  private final BoardMcpStatus mcp;
  private final NotificationProblems notifications;

  @GetMapping("/r/{id}/problems")
  ModelAndView problems(@PathVariable String id, HttpSession session) throws IOException {
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    final Status status = mcp.cached(board);
    return new ModelAndView("board/problems").addObject("board", board)
        .addObject("mcpProblem", status.result().state() == State.CURRENT ? null : status)
        .addObject("branchProblems", readiness.problems(board))
        .addObject("settingsToken", FormToken.forSession(session))
        .addObject("ticketProblems", tickets.forBoard(board))
        .addObject("notificationProblems", notifications.list(id))
        .addObject("hookProblems", hooks.list(board));
  }

  @PostMapping("/r/{id}/problems/check-branches")
  String checkBranches(@PathVariable String id, HttpSession session,
      @RequestParam(name = "settingsToken", defaultValue = "") String token,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reopen Problems to check the branches.");
    if (!startup.ready()) {
      return "redirect:/setup";
    }
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    readiness.refresh(board).ifPresent(source ->
        redirect.addFlashAttribute("checkedCommit", source.commit()));
    return "redirect:/r/{id}/problems";
  }
}
