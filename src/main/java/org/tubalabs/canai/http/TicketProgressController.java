package org.tubalabs.canai.http;

import java.io.IOException;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.TicketProgress;
import org.tubalabs.canai.app.ticket.execution.TicketProgress.Estimate;

@RestController
@RequiredArgsConstructor
class TicketProgressController {
  private final BoardBaseService boards;
  private final StartupChecks startup;
  private final TicketProgress progress;

  @GetMapping("/r/{id}/progress")
  ResponseEntity<Map<String, Estimate>> estimates(@PathVariable String id) throws IOException {
    if (!startup.ready() || boards.find(id).isEmpty()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(progress.forBoard(id));
  }
}
