package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.NoSuchElementException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.TicketProgress;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;

@Controller
@RequiredArgsConstructor
@RequestMapping("/r/{id}/tickets/{ticketId}/ai-history")
class TicketAiHistoryController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final StartupChecks startup;
  private final ModelPricingService pricing;
  private final TicketProgress progress;

  @GetMapping
  ModelAndView history(@PathVariable String id, @PathVariable String ticketId,
      HttpServletResponse response) throws IOException {
    final TicketId key = TicketController.parseTicketId(ticketId);
    final BoardBaseDbo board = board(id);
    final TicketGitRepoStorage store = store(board, key);
    response.setHeader("Cache-Control", "no-store");
    return new ModelAndView("fragments/ticket-history :: history", "history",
        store.readConsistently(key, () ->
            TicketAiHistory.read(store, key, new TicketCostEstimator(pricing),
                progress.running(id, key))))
        .addObject("gitLinks", TicketGitLinks.from(board.gitPath()));
  }

  @GetMapping(value = "/{exchange}", produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<Messages> messages(@PathVariable String id, @PathVariable String ticketId,
      @PathVariable String exchange) throws IOException {
    final TicketId key = TicketController.parseTicketId(ticketId);
    final TicketGitRepoStorage store = store(board(id), key);
    final UUID uuid;
    try {
      uuid = TicketFields.uuid(exchange);
    } catch (final IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown exchange", e);
    }
    final Messages messages = store.readConsistently(key, () -> new Messages(
        store.prompts().find(key, uuid).orElseThrow().message(),
        store.promptResponses().find(key, uuid)
            .map(TicketPromptResponseDbo::message).orElse(null)));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .header("X-Content-Type-Options", "nosniff").body(messages);
  }

  private BoardBaseDbo board(String id) throws IOException {
    if (!startup.ready()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }
    return boards.find(id).orElseThrow();
  }

  private TicketGitRepoStorage store(BoardBaseDbo board, TicketId ticket) throws IOException {
    final TicketGitRepoStorage view = tickets.display(board);
    if (view.historyLoading(ticket)) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "History is loading");
    }
    return view;
  }

  @ExceptionHandler(NoSuchElementException.class)
  ResponseEntity<Void> missing() {
    return ResponseEntity.notFound().build();
  }

  record Messages(String request, String response) {
  }
}
