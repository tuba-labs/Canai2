package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.prompts.FactRewriter;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryReview;
import org.tubalabs.canai.board.memories.MemoryReview.Edit;
import org.tubalabs.canai.board.memories.MemoryReview.Mode;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;

@RestController
@RequiredArgsConstructor
@Slf4j
class FactRewriteController {
  private final KnowledgePage page;
  private final BoardMemoryManager knowledge;
  private final FactRewriter rewriter;
  private final RestartAdmission admission;
  private final StartupChecks startup;

  @PostMapping("/r/{id}/knowledge/entries/rewrite")
  ResponseEntity<?> entry(@PathVariable String id, @RequestParam UUID entry,
      @RequestParam String token, @RequestParam String revision, @RequestParam String body,
      HttpSession session) throws IOException {
    FormToken.require(session, token, "Reopen the entry.");
    final BoardBaseDbo board = page.board(id);
    return rewrite(board, "", false, () -> knowledge.forBoard(board).preview(entry, revision, body));
  }

  @PostMapping("/r/{id}/knowledge/proposals/{proposal}/rewrite")
  ResponseEntity<?> proposal(@PathVariable String id, @PathVariable UUID proposal,
      @RequestParam String token, @RequestParam Optional<TicketId> ticket,
      @RequestParam(defaultValue = "") String revision,
      @RequestParam(defaultValue = "NEW") Mode mode,
      @RequestParam(defaultValue = "") String instruction,
      @RequestParam String body, HttpSession session) throws IOException {
    FormToken.require(session, token, "Reopen the Product knowledge suggestion.");
    final BoardBaseDbo board = page.board(id);
    return rewrite(board, instruction, false, () -> knowledge.suggestionsForBoard(board)
        .preview(proposal, ticket, revision, new Edit(mode, body, false)));
  }

  @PostMapping("/r/{id}/knowledge/proposals/{proposal}/split-drafts")
  ResponseEntity<?> split(@PathVariable String id, @PathVariable UUID proposal,
      @RequestParam String token, @RequestParam String revision, @RequestParam String body,
      HttpSession session) throws IOException {
    FormToken.require(session, token, "Reopen the Product knowledge suggestion.");
    final BoardBaseDbo board = page.board(id);
    return rewrite(board, "", true, () -> {
      knowledge.requireEnabled(board);
      final MemoryReview review = knowledge.suggestionsForBoard(board).pending().stream()
          .filter(item -> item.suggestion().id().equals(proposal) && item.canSplit())
          .findFirst().orElseThrow(() -> new IllegalArgumentException("Unavailable proposal."));
      return knowledge.suggestionsForBoard(board).preview(proposal, review.suggestion().ticket(),
          revision, new Edit(revision.isEmpty() ? Mode.NEW : Mode.MERGE, body, false));
    });
  }

  private ResponseEntity<?> rewrite(BoardBaseDbo board, String instruction, boolean split,
      Preview preview) {
    try (final Permit permit = admission.interactive(Operation.FACT_REWRITE, board)) {
      if (!startup.ready()) {
        return error(HttpStatus.SERVICE_UNAVAILABLE, "Board setup is incomplete.");
      }
      final String text = preview.load().memory();
      return ResponseEntity.ok(split ? rewriter.split(board, text)
          : rewriter.suggest(board, text, instruction));
    } catch (final MemoryReviewConflict e) {
      return error(HttpStatus.CONFLICT, e.getMessage());
    } catch (final InvalidPromptReplyException e) {
      return error(HttpStatus.BAD_GATEWAY, "No valid fact within the limit. Try again.");
    } catch (final AgentException e) {
      log.warn("Fact rewrite failed on board {}", board.id(), e);
      return error(HttpStatus.BAD_GATEWAY, "Check the design engine and try again.");
    } catch (final IllegalArgumentException e) {
      return error(HttpStatus.BAD_REQUEST, "Check the result text and rewrite template.");
    } catch (final IOException | UncheckedIOException e) {
      log.warn("Cannot prepare fact rewrite on board {}", board.id(), e);
      return error(HttpStatus.SERVICE_UNAVAILABLE, "Could not prepare the rewrite. Try again.");
    }
  }

  private static ResponseEntity<?> error(HttpStatus status, String message) {
    return ResponseEntity.status(status).body(Map.of("error", message));
  }

  @FunctionalInterface
  private interface Preview {
    MemoryDbo load() throws IOException;
  }
}
