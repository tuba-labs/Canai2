package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequiredArgsConstructor
@Slf4j
class TicketCategoryController {
  private final BoardBaseService boards;
  private final BoardMemoryManager memories;
  private final StartupChecks startup;

  @PostMapping(path = "/r/{id}/tickets/categories", produces = "text/plain;charset=UTF-8")
  ResponseEntity<String> create(@PathVariable("id") String id,
      @RequestParam(name = "name", defaultValue = "") String name,
      @RequestParam(name = "ticketToken", defaultValue = "") String token,
      HttpSession session) throws IOException {
    FormToken.require(session, token, "Reopen the Register ticket form.");
    if (!startup.ready()) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body("Board setup is incomplete.");
    }
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    try {
      return ResponseEntity.ok(memories.forBoard(board).createCategory(name));
    } catch (final IllegalArgumentException e) {
      return ResponseEntity.badRequest().body(e.getMessage());
    } catch (final IOException | UncheckedIOException e) {
      log.error("Could not create a knowledge category on board {}", board.id(), e);
      return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
          .body("Could not save the category to this board.");
    }
  }
}
