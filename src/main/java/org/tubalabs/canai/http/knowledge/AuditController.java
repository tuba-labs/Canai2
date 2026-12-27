package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.knowledge.audit.AuditProgress;
import org.tubalabs.canai.app.knowledge.audit.KnowledgeAudits;
import org.tubalabs.canai.board.knowledge.audit.AuditDecision;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding.Action;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequestMapping("/r/{id}/knowledge/audit")
@RequiredArgsConstructor
class AuditController {
  private final KnowledgePage page;
  private final KnowledgeAudits audits;

  @GetMapping
  ModelAndView open(@PathVariable String id, HttpSession session) throws IOException {
    final BoardBaseDbo board = page.board(id);
    final ModelAndView view = page.view(board, session, "audit")
        .addObject("progress", audits.progress(board)).addObject("actions", Action.values());
    try {
      return view.addObject("report", audits.latest(board).orElse(null))
          .addObject("factLimit", page.factLimit(board));
    } catch (final IOException | UncheckedIOException e) {
      return KnowledgePage.unavailable(view, e);
    }
  }

  @GetMapping("/progress")
  @ResponseBody
  AuditProgress progress(@PathVariable String id) throws IOException {
    return audits.progress(page.board(id));
  }

  @PostMapping
  ModelAndView generate(@PathVariable String id, HttpSession session, @RequestParam String token)
      throws IOException {
    FormToken.require(session, token, "Reopen the knowledge audit.");
    try {
      audits.start(page.board(id));
      return new ModelAndView("redirect:/r/{id}/knowledge/audit");
    } catch (final IllegalArgumentException e) {
      return KnowledgePage.error(open(id, session), HttpStatus.CONFLICT, e.getMessage());
    }
  }

  @PostMapping("/decide")
  ModelAndView decide(@PathVariable String id, HttpSession session, @RequestParam String token,
      @RequestParam UUID report, @RequestParam UUID entry, @RequestParam Action action,
      @RequestParam Optional<UUID> target, @RequestParam(defaultValue = "") String targetRevision,
      @RequestParam(defaultValue = "") String summary, @RequestParam(defaultValue = "") String body,
      @RequestParam(defaultValue = "false") boolean confirmed, RedirectAttributes redirect)
      throws IOException {
    FormToken.require(session, token, "Reopen the knowledge audit.");
    try {
      final AuditDecision choice = new AuditDecision(action, target, targetRevision, summary, body,
          confirmed);
      final BoardBaseDbo board = page.board(id);
      audits.decide(board, report, entry, choice, page.factLimit(board));
      redirect.addFlashAttribute("knowledgeNotice", switch (action) {
        case KEEP -> "Kept the original entry.";
        case REWRITE -> "Saved the revised entry.";
        case MERGE -> "Saved the merged text and removed the original entry.";
        case DELETE -> "Deleted the entry.";
      });
      return new ModelAndView("redirect:/r/{id}/knowledge/audit");
    } catch (final IllegalArgumentException | MemoryReviewConflict e) {
      return KnowledgePage.error(open(id, session), HttpStatus.CONFLICT, e.getMessage());
    } catch (final IOException | UncheckedIOException e) {
      return KnowledgePage.error(open(id, session), HttpStatus.INTERNAL_SERVER_ERROR,
          "Could not confirm this decision. Check both entries before retrying.");
    }
  }
}
