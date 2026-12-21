package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.NoSuchElementException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.delivery.DeliveryHistory;
import org.tubalabs.canai.app.report.BlogReceipts;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

@Controller
@RequiredArgsConstructor
class TicketPublicationController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final StartupChecks startup;
  private final DeliveryHistory deliveries;

  @GetMapping("/r/{id}/tickets/{ticketId}/publications")
  ModelAndView history(@PathVariable String id, @PathVariable String ticketId,
      HttpServletResponse response) throws IOException {
    if (!startup.ready()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }
    final TicketId key = TicketController.parseTicketId(ticketId);
    final BoardBaseDbo board = boards.find(id).orElseThrow();
    final TicketGitRepoStorage store = tickets.display(board);
    if (store.historyLoading(key)) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "History is loading");
    }
    store.metadata(key);
    response.setHeader("Cache-Control", "no-store");
    final BlogReceipts receipts = new BlogReceipts(boards.boardCheckoutDirectory(board), board);
    return new ModelAndView("fragments/ticket-history :: publications", "publications",
        PublicationView.rows(receipts.history(key), deliveries.history(board.id(), key)));
  }

  @ExceptionHandler(NoSuchElementException.class)
  ResponseEntity<Void> missing() {
    return ResponseEntity.notFound().build();
  }
}
