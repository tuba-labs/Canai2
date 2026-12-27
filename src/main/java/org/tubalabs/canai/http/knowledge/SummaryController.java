package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.prompts.SummaryRewriter;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.knowledge.KnowledgeConflict;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.board.memories.SummaryReview;
import org.tubalabs.canai.board.memories.SummaryReview.Entry;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.ai.AgentException;

@RestController
@RequestMapping("/r/{id}/knowledge/summaries")
@RequiredArgsConstructor
@Slf4j
class SummaryController {
  private final KnowledgePage page;
  private final BoardMemoryManager knowledge;
  private final SummaryRewriter rewriter;
  private final RestartAdmission admission;
  private final StartupChecks startup;
  private final BoardActivity activity;

  @PostMapping
  Scope scope(@PathVariable String id, @RequestHeader("X-Canai-Token") String token,
      HttpSession session) throws IOException {
    FormToken.require(session, token, "Reopen Knowledge.");
    final SummaryReview review = review(page.board(id));
    return new Scope(review.products().listCategories(), review.entries());
  }

  @PostMapping("/suggest")
  ResponseEntity<?> suggest(@PathVariable String id, @RequestHeader("X-Canai-Token") String token,
      @RequestBody Entry entry, HttpSession session) throws IOException {
    FormToken.require(session, token, "Reopen Knowledge.");
    final BoardBaseDbo board = page.board(id);
    try (final Permit permit = admission.interactive(Operation.SUMMARY_REWRITE, board)) {
      if (!startup.ready()) {
        return error(HttpStatus.SERVICE_UNAVAILABLE, "Board setup is incomplete.");
      }
      if (entry.kind() == null || entry.id() == null) {
        return error(HttpStatus.BAD_REQUEST, "Choose a saved entry.");
      }
      return ResponseEntity.ok(rewriter.suggest(board, entry, review(board).text(entry)));
    } catch (final MemoryReviewConflict | KnowledgeConflict e) {
      return error(HttpStatus.CONFLICT, e.getMessage());
    } catch (final AgentException e) {
      log.warn("Summary rewrite failed on board {}", id, e);
      return error(HttpStatus.BAD_GATEWAY, "Check the design engine and try again.");
    } catch (final IllegalArgumentException e) {
      return error(HttpStatus.BAD_GATEWAY, "No valid short summary. Try again.");
    } catch (final IOException | UncheckedIOException e) {
      log.warn("Could not prepare a summary on board {}", id, e);
      return error(HttpStatus.SERVICE_UNAVAILABLE, "Could not read this entry. Try again.");
    }
  }

  @PostMapping("/apply")
  List<Result> apply(@PathVariable String id, @RequestHeader("X-Canai-Token") String token,
      @RequestBody List<Decision> decisions, HttpSession session) throws IOException {
    FormToken.require(session, token, "Reopen Knowledge.");
    final BoardBaseDbo board = page.board(id);
    final SummaryReview review = review(board);
    final List<Result> results = decisions.stream().map(item -> save(board, review, item)).toList();
    if (results.stream().anyMatch(Result::changed)) {
      activity.written(id);
    }
    return results;
  }

  private Result save(BoardBaseDbo board, SummaryReview review, Decision decision) {
    if (decision == null || !decision.accepted()) {
      return new Result(false, "", "");
    }
    final Entry entry = decision.entry();
    if (entry == null || entry.kind() == null || entry.id() == null) {
      return new Result(false, "", "Missing entry.");
    }
    try {
      knowledge.requireEnabled(board);
      final Entry saved = review.apply(entry, decision.summary());
      return new Result(!entry.equals(saved), saved.revision(), "");
    } catch (final MemoryReviewConflict | IllegalArgumentException e) {
      return new Result(false, "", e.getMessage());
    } catch (final IOException | UncheckedIOException e) {
      log.warn("Could not save summary for {}", entry.id(), e);
      return new Result(false, "", "Could not confirm the save. Check the entry before retrying.");
    }
  }

  private SummaryReview review(BoardBaseDbo board) throws IOException {
    return new SummaryReview(knowledge.forBoard(board), knowledge.lessonsForBoard(board),
        page.factLimit(board));
  }

  private static ResponseEntity<?> error(HttpStatus status, String message) {
    return ResponseEntity.status(status).body(Map.of("error", message));
  }

  record Scope(List<String> categories, List<Entry> entries) {
  }

  record Decision(Entry entry, boolean accepted, String summary) {
  }

  record Result(boolean changed, String revision, String error) {
  }
}
