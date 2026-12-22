package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.security.Principal;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.http.BoardBatchResponse;
import org.tubalabs.canai.http.BoardOperationAccess;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequiredArgsConstructor
class ManualTestApprovalController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final StartupChecks startup;
  private final BoardBatchResponse batches;
  private final BoardOperationAccess access;

  @PostMapping("/r/{id}/tickets/approve-all")
  String approve(@PathVariable String id, @RequestParam(required = false) List<String> selected,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      @RequestParam(defaultValue = "false") boolean approveAllGoals,
      @RequestHeader HttpHeaders headers, HttpServletRequest request, HttpServletResponse response,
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
    final String tester = user == null ? "Local user" : user.getName();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final ManualTestApprovalBatch batch = new ManualTestApprovalBatch(id,
        store.testResponses(), tester, selected, approveAllGoals);
    if (batch.tickets().stream().anyMatch(store::isYolo)) {
      access.require(request, board);
    }
    return batches.send(headers, response, redirect, batch::run);
  }
}
