package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.board.memories.MemoryReview.Edit;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.http.FormToken;

@RestController
@RequiredArgsConstructor
@Slf4j
class BulkReviewController {
  private final KnowledgePage page;
  private final BoardMemoryManager knowledge;

  @PostMapping("/r/{id}/knowledge/proposals/apply")
  List<Result> apply(@PathVariable String id, @RequestHeader("X-Canai-Token") String token,
      @RequestBody List<Decision> decisions, HttpSession session) throws IOException {
    FormToken.require(session, token, "Reopen the Product knowledge suggestions.");
    final MemorySuggestionService reviews = knowledge.suggestionsForBoard(page.board(id));
    return decisions.stream().map(decision -> apply(reviews, decision)).toList();
  }

  private Result apply(MemorySuggestionService reviews, Decision decision) {
    if (decision == null || decision.id() == null) {
      return new Result(null, false, "Missing proposal.");
    }
    final UUID id = decision.id();
    try {
      if (decision.action() == Action.REJECT) {
        reviews.reject(id);
      } else if (decision.action() == Action.ACCEPT && decision.edit() != null
          && decision.edit().mode() != null && decision.edit().body() != null) {
        reviews.accept(id, decision.revision(), decision.edit());
      } else {
        return new Result(id, false, "Choose a review action for this entry.");
      }
      return new Result(id, true, "");
    } catch (final MemoryReviewConflict | IllegalArgumentException e) {
      return new Result(id, false, e.getMessage());
    } catch (final IOException | UncheckedIOException e) {
      log.error("Could not confirm review of proposal {}", id, e);
      return new Result(id, false, "Check History before retrying this decision.");
    }
  }

  enum Action {
    ACCEPT, REJECT
  }

  record Decision(UUID id, Action action, String revision, Edit edit) {
  }

  record Result(UUID id, boolean applied, String error) {
  }
}
