package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.compatibility.InstructionReview;
import org.tubalabs.canai.app.compatibility.InstructionReview.Result;
import org.tubalabs.canai.app.compatibility.MigrationPlan;
import org.tubalabs.canai.app.compatibility.ReviewFailure;
import org.tubalabs.canai.app.compatibility.ReviewedPublication;
import org.tubalabs.canai.app.jobs.BoardJob;
import org.tubalabs.canai.app.jobs.BoardJobs;
import org.tubalabs.canai.app.settings.BoardSettingsManager;

@Controller
@RequestMapping("/r/{id}/settings/jobs")
@RequiredArgsConstructor
class BoardJobsController {
  private static final String JOBS = "redirect:/r/{id}/settings#jobs";
  private static final String PROBLEMS = "redirect:/r/{id}/problems#compatibility";
  private static final String PREVIEW = "documentReview";
  private final BoardBaseService boards;
  private final BoardJobs jobs;
  private final BoardSettingsManager settings;
  private final InstructionReview review;
  private final ReviewedPublication publication;

  @PostMapping("/run")
  String start(@PathVariable String id, @RequestParam BoardJob job, HttpSession session,
      @RequestParam(defaultValue = "") String settingsToken) throws IOException {
    final BoardBaseDbo board = authorized(id, session, settingsToken);
    if (job.ai() && settings.knowledgeDisabled(board)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT);
    }
    jobs.start(board, job, true);
    return JOBS;
  }

  @PostMapping("/knowledge")
  String toggle(@PathVariable String id, @RequestParam boolean enabled, HttpSession session,
      @RequestParam(defaultValue = "") String settingsToken) throws IOException {
    final BoardBaseDbo board = authorized(id, session, settingsToken);
    settings.knowledgeEnabled(board, enabled);
    review.invalidate(board);
    session.removeAttribute(MigrationSelection.KEY);
    session.removeAttribute(PREVIEW);
    if (enabled) {
      jobs.start(board, BoardJob.COMPATIBILITY, true);
    }
    return JOBS;
  }

  @PostMapping("/migration")
  String migrate(@PathVariable String id, @RequestParam UUID assessmentId,
      @RequestParam(defaultValue = "") String settingsToken, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    final BoardBaseDbo board = authorized(id, session, settingsToken);
    session.removeAttribute(PREVIEW);
    if (settings.knowledgeDisabled(board)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT);
    }
    try {
      if (MigrationSelection.find(session, review.latest(board)).isEmpty()) {
        final Result analysis = review.migrate(board, assessmentId);
        session.setAttribute(MigrationSelection.KEY,
            new MigrationSelection(assessmentId, analysis));
      }
    } catch (final IOException | RuntimeException failure) {
      redirect.addFlashAttribute("reviewError", "Migration analysis failed. "
          + ReviewFailure.explain(failure));
    }
    return PROBLEMS;
  }

  @PostMapping("/preview")
  String preview(@PathVariable String id, @RequestParam UUID assessmentId,
      @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam(required = false) UUID migrationId,
      @RequestParam(required = false) Set<Integer> selected, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    final BoardBaseDbo board = authorized(id, session, settingsToken);
    final Result result = review.latest(board);
    session.removeAttribute(PREVIEW);
    if (settings.knowledgeDisabled(board) || result == null
        || !assessmentId.equals(result.id())) {
      redirect.addFlashAttribute("reviewError", "Run compatibility again and review the result.");
      return PROBLEMS;
    }
    try {
      final Result source = migrationId == null ? result : MigrationSelection.find(session, result)
          .filter(saved -> saved.id().equals(migrationId))
          .orElseThrow(() -> new IllegalArgumentException("Reopen the migration review."));
      if (migrationId != null && (selected == null || selected.isEmpty())) {
        throw new IllegalArgumentException("Select at least one requirement to migrate.");
      }
      final MigrationPlan plan = MigrationPlan.preview(source,
          selected == null ? Set.of() : selected);
      final UUID key = UUID.randomUUID();
      session.setAttribute(PREVIEW, new Preview(key, plan));
      return "redirect:/r/{id}/settings/jobs/review/" + key;
    } catch (final IllegalArgumentException e) {
      redirect.addFlashAttribute("reviewError", e.getMessage());
      return PROBLEMS;
    }
  }

  @GetMapping("/review/{key}")
  ModelAndView show(@PathVariable String id, @PathVariable UUID key, HttpSession session)
      throws IOException {
    final BoardBaseDbo board = find(id);
    final MigrationPlan plan = pending(session, key, board, false);
    return new ModelAndView("board/document-review").addObject("board", board)
        .addObject("plan", plan).addObject("key", key)
        .addObject("settingsToken", FormToken.forSession(session));
  }

  @PostMapping("/review/{key}")
  String decide(@PathVariable String id, @PathVariable UUID key, HttpSession session,
      @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam(defaultValue = "false") boolean approve, RedirectAttributes redirect)
      throws IOException {
    final BoardBaseDbo board = authorized(id, session, settingsToken);
    final MigrationPlan plan = pending(session, key, board, true);
    if (approve) {
      try {
        redirect.addFlashAttribute("publishedDocuments", publication.publish(board, plan));
      } catch (final IOException | RuntimeException failure) {
        redirect.addFlashAttribute("reviewError", "Publication unconfirmed. Check testing and "
            + "Knowledge for saved changes, then run compatibility again for a new preview.");
      }
    }
    return PROBLEMS;
  }

  private MigrationPlan pending(HttpSession session, UUID key, BoardBaseDbo board,
      boolean consume) {
    synchronized (session) {
      if (session.getAttribute(PREVIEW) instanceof Preview preview && key.equals(preview.key())
          && board.equals(preview.plan().review().inputs().board())) {
        if (consume) {
          session.removeAttribute(PREVIEW);
        }
        return preview.plan();
      }
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Review expired.");
    }
  }

  private BoardBaseDbo authorized(String id, HttpSession session, String token) throws IOException {
    FormToken.require(session, token, "Reopen Board settings.");
    return find(id);
  }

  private BoardBaseDbo find(String id) throws IOException {
    return boards.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }

  private record Preview(UUID key, MigrationPlan plan) {
  }
}
