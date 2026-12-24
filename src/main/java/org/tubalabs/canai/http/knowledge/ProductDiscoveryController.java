package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.prompts.ProductDiscovery;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;

@RestController
@RequiredArgsConstructor
@Slf4j
class ProductDiscoveryController {
  private final ProductDiscovery discovery;
  private final KnowledgePage page;
  private final StartupChecks startup;

  @PostMapping("/r/{id}/knowledge/categories/discover")
  ResponseEntity<?> discover(@PathVariable String id, @RequestParam String token,
      @RequestParam String category, @RequestParam UUID categoryId, HttpSession session)
      throws IOException {
    FormToken.require(session, token, "Reopen the category editor.");
    final BoardBaseDbo board = page.board(id);
    if (!startup.ready()) {
      return error(HttpStatus.SERVICE_UNAVAILABLE, "Board setup is incomplete.");
    }
    try {
      return ResponseEntity.ok(Map.of("count", discovery.discover(board, category, categoryId)));
    } catch (final ProductDiscovery.Busy e) {
      return error(HttpStatus.CONFLICT, "Discovery is already running for this category.");
    } catch (final MemoryReviewConflict e) {
      return error(HttpStatus.CONFLICT, e.getMessage());
    } catch (final AgentException | InvalidPromptReplyException e) {
      log.warn("Product discovery failed on board {}", id, e);
      return error(HttpStatus.BAD_GATEWAY,
          "Discovery failed. Check the investigation engine and try again.");
    } catch (final IllegalArgumentException e) {
      return error(HttpStatus.CONFLICT, "Check Knowledge settings and reopen the category.");
    } catch (final IOException | UncheckedIOException e) {
      log.warn("Cannot confirm Product discovery on board {}", id, e);
      return error(HttpStatus.SERVICE_UNAVAILABLE,
          "Could not confirm discovery. Check Proposed before trying again.");
    }
  }

  private static ResponseEntity<?> error(HttpStatus status, String message) {
    return ResponseEntity.status(status).body(Map.of("error", message));
  }
}
