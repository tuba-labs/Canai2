package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BoardSkills;
import org.tubalabs.canai.app.settings.BoardSkills.Library;
import org.tubalabs.canai.app.settings.BoardSkills.Review;
import org.tubalabs.canai.app.settings.SkillConflict;
import org.tubalabs.canai.board.skills.InvalidSkill;
import org.tubalabs.canai.board.skills.SkillCatalog;
import org.tubalabs.canai.board.skills.SkillDbo;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitOperationException;
import org.tubalabs.canai.integration.git.GitSkills.Change;
import org.tubalabs.canai.integration.git.GitSkills.Publication;
import org.tubalabs.canai.integration.github.GitHubAppException;

@Controller
@RequestMapping("/r/{id}/knowledge/skills")
@RequiredArgsConstructor
class SkillController {
  private final KnowledgePage page;
  private final BoardSkills skills;

  @GetMapping
  ModelAndView editor(@PathVariable String id, HttpSession session,
      @RequestParam Optional<String> directory,
      @RequestParam(defaultValue = "false") boolean refresh,
      @RequestParam(defaultValue = "false") boolean create) throws IOException {
    final BoardBaseDbo board = page.board(id);
    final ModelAndView view = page.view(board, session, "skills");
    try {
      final Library library = skills.open(board, refresh);
      final SkillCatalog catalog = library.catalog();
      view.addObject("catalog", catalog).addObject("branch", library.branch());
      if (create) {
        view.addObject("skill", new SkillDbo("", "", ""));
      } else {
        final Optional<String> selection = directory.filter(name -> !refresh
            || catalog.entries().stream().anyMatch(entry -> entry.directory().equals(name)));
        if (!selection.equals(directory)) {
          view.addObject("knowledgeNotice", "The selected skill is no longer available.");
        }
        selection.map(catalog::find).or(() -> catalog.entries().stream().findFirst())
            .ifPresent(entry -> view.addObject("selected", entry)
                .addObject("skill", entry.skill()));
      }
      return view;
    } catch (final InvalidSkill e) {
      return KnowledgePage.error(view, HttpStatus.BAD_REQUEST, e.getMessage())
          .addObject("unavailable", true);
    } catch (final IOException | GitCheckoutException | GitHubAppException e) {
      return KnowledgePage.error(view, HttpStatus.SERVICE_UNAVAILABLE,
          "Cannot read repository skills. Check testing branch access and use regular "
              + "directories under .agents/skills without links or conflicting names.")
          .addObject("unavailable", true);
    }
  }

  @PostMapping("/review")
  @ResponseBody
  Preview review(@PathVariable String id, HttpSession session, @RequestParam String token,
      @RequestParam String branch, @RequestParam String revision,
      @RequestParam Optional<String> directory, @RequestParam String skillName,
      @RequestParam String description, @RequestParam String instructions) throws IOException {
    FormToken.require(session, token, "Reopen Skills.");
    final SkillDbo draft = new SkillDbo(skillName, normalize(description), normalize(instructions));
    final Review review = skills.review(page.board(id), branch, revision, directory, draft);
    final SkillReview pending = SkillReview.remember(session, id, review);
    final Change change = review.change();
    return new Preview(pending.key(), branch, change.path(), change.before(), change.after());
  }

  private String normalize(String text) {
    return text.replace("\r\n", "\n").replace('\r', '\n');
  }

  @PostMapping("/confirm")
  ModelAndView confirm(@PathVariable String id, HttpSession session, @RequestParam String token,
      @RequestParam String confirmation, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reopen Skills.");
    final Review review = SkillReview.consume(session, id, confirmation);
    final Publication result = skills.save(page.board(id), review);
    redirect.addAttribute("directory", review.change().directory());
    redirect.addFlashAttribute("knowledgeNotice", "Saved to "
        + review.branches().testingBranch().orElseThrow() + " in "
        + result.commit().substring(0, 10) + "." + (result.refreshed() ? ""
        : " Resolve local changes before refreshing the source checkout."));
    return new ModelAndView("redirect:/r/{id}/knowledge/skills");
  }

  @ExceptionHandler({InvalidSkill.class, SkillConflict.class, IOException.class,
      GitCheckoutException.class, GitHubAppException.class})
  ModelAndView rejected(Exception failure) {
    final ModelAndView error = new ModelAndView("fragments/skills :: error");
    if (failure instanceof InvalidSkill invalid) {
      invalid.getField().ifPresent(field -> error.addObject("skillField", field));
      return KnowledgePage.error(error, HttpStatus.BAD_REQUEST, failure.getMessage());
    }
    if (failure instanceof SkillConflict || failure instanceof GitOperationException git
        && git.failure() == GitFailure.TARGET_CHANGED) {
      return KnowledgePage.error(error, HttpStatus.CONFLICT, new SkillConflict().getMessage());
    }
    return KnowledgePage.error(error, HttpStatus.SERVICE_UNAVAILABLE,
        "Could not confirm the change. Check the latest version, repository access and "
            + "branch protection before reviewing again.");
  }

  record Preview(UUID key, String branch, String path, String before, String after) {
  }
}
