package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.app.ticket.execution.TicketWorkerActivity;

@Controller
@RequiredArgsConstructor
class RetryFailedController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final StartupChecks startup;
  private final BoardBatchResponse batches;
  private final DependencyGate dependencies;
  private final Optional<TicketWorkerActivity> activity;

  @PostMapping(value = "/r/{id}/tickets/retry-failed",
      produces = MediaType.APPLICATION_NDJSON_VALUE)
  void retry(@PathVariable String id, @RequestParam List<String> selected,
      @RequestParam(name = "ticketToken", defaultValue = "") String token,
      HttpSession session, HttpServletResponse response) throws IOException {
    FormToken.require(session, token, "Reload the board before retrying.");
    if (!startup.ready()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    final List<RetrySelection> checks = RetrySelection.parse(selected);
    if (checks.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select a failure to retry.");
    }
    final RetryFailedBatch batch = new RetryFailedBatch(board, tickets.forBoard(board),
        dependencies, activity);
    batches.stream(response, updates -> batch.run(checks, updates));
  }
}
