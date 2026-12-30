package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.memories.EntryDecision;
import org.tubalabs.canai.board.memories.MemoryReview;
import org.tubalabs.canai.board.memories.MemoryReview.Edit;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.memories.ProductDecision;
import org.tubalabs.canai.http.FormToken;

@RestController
@RequiredArgsConstructor
@Slf4j
class BulkReviewController {
  private final KnowledgePage page;
  private final BoardActivity activity;
  private final BoardMemoryManager knowledge;
  private final BoardTicketManager tickets;

  @PostMapping("/r/{id}/knowledge/proposals/{proposal}/resolve")
  Resolution resolve(@PathVariable String id, @PathVariable UUID proposal,
      @RequestHeader("X-Canai-Token") String token, @RequestBody ProductDecision decision,
      HttpSession session) throws IOException {
    FormToken.require(session, token, "Reopen the Product knowledge suggestion.");
    final BoardBaseDbo board = page.board(id);
    try {
      knowledge.requireEnabled(board);
      knowledge.suggestionsForBoard(board).resolve(proposal, decision, page.factLimit(board),
          tickets.forBoard(board));
      activity.written(id);
      return new Resolution(proposal, true, "", "");
    } catch (final MemoryReviewConflict | IllegalArgumentException e) {
      return new Resolution(proposal, false, e.getMessage(), InvalidSetting.fieldOf(e).orElse(""));
    } catch (final IOException | UncheckedIOException e) {
      log.error("Could not confirm review of proposal {}", proposal, e);
      return new Resolution(proposal, false, "Check History before retrying this decision.", "");
    }
  }

  record Resolution(UUID id, boolean applied, String error, String field) {
  }

  @PostMapping("/r/{id}/knowledge/proposals/{proposal}/decision")
  Result decide(@PathVariable String id, @PathVariable UUID proposal,
      @RequestHeader("X-Canai-Token") String token, @RequestParam EntryDecision.Action action,
      @RequestParam String revision, @RequestParam Optional<UUID> exchange,
      @RequestParam Optional<String> body, HttpSession session) throws IOException {
    FormToken.require(session, token, "Reopen the Knowledge suggestion.");
    final BoardBaseDbo board = page.board(id);
    try {
      knowledge.requireEnabled(board);
      if (body.isPresent() && revision.isEmpty()) {
        return new Result(proposal, false, "Review the entry before replacing its text.");
      }
      knowledge.suggestionsForBoard(board).decide(new EntryDecision(proposal, action, revision,
          Optional.empty(), exchange, body), tickets.forBoard(board));
      activity.written(id);
      return new Result(proposal, true, "");
    } catch (final MemoryReviewConflict | IllegalArgumentException e) {
      return new Result(proposal, false, e.getMessage());
    }
  }

  @PostMapping("/r/{id}/knowledge/proposals/apply")
  List<Result> apply(@PathVariable String id, @RequestHeader("X-Canai-Token") String token,
      @RequestBody List<Decision> decisions, HttpSession session) throws IOException {
    FormToken.require(session, token, "Reopen the Product knowledge suggestions.");
    final BoardBaseDbo board = page.board(id);
    knowledge.requireEnabled(board);
    final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
    final Set<UUID> individual = reviews.pending().stream().filter(MemoryReview::individual)
        .map(review -> review.suggestion().id()).collect(Collectors.toSet());
    if (decisions.stream().anyMatch(decision -> decision != null
        && decision.id() != null && individual.contains(decision.id()))) {
      return decisions.stream().map(decision -> new Result(decision == null ? null : decision.id(),
          false, "Review individual proposals separately from batch decisions.")).toList();
    }
    final List<Result> results = decisions.stream().map(decision -> apply(reviews, decision))
        .toList();
    if (results.stream().anyMatch(Result::applied)) {
      activity.written(id);
    }
    return results;
  }

  private Result apply(MemorySuggestionService reviews, Decision decision) {
    if (decision == null || decision.id() == null) {
      return new Result(null, false, "Missing proposal.");
    }
    final UUID id = decision.id();
    try {
      if (decision.action() == Action.REJECT) {
        reviews.reject(id);
      } else if (decision.edit() == null || decision.edit().mode() == null
          || decision.edit().body() == null || decision.action() == null) {
        return new Result(id, false, "Choose a review action for this entry.");
      } else if (decision.action() == Action.LESSON) {
        reviews.acceptAsLesson(id, Optional.empty(), decision.revision(), decision.edit());
      } else {
        reviews.accept(id, decision.revision(), decision.edit());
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
    ACCEPT, LESSON, REJECT
  }

  record Decision(UUID id, Action action, String revision, Edit edit) {
  }

  record Result(UUID id, boolean applied, String error) {
  }
}
