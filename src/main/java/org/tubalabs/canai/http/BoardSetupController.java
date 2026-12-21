package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Map;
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
import org.tubalabs.canai.app.settings.BoardBranchSetup;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.BranchPlan;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.github.GitHubAppException;

@Controller
@RequestMapping("/r/{id}/setup")
@RequiredArgsConstructor
class BoardSetupController {
  private static final String ACCESS = "Could not read remote branches. Check the connection "
      + "and repository read access, then retry.";
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final BoardBranchSetup setup;

  @GetMapping
  ModelAndView branches(@PathVariable String id) throws IOException {
    final BoardBaseDbo board = board(id);
    final ModelAndView page = new ModelAndView("board/setup").addObject("board", board);
    try {
      final BoardBranches saved = settings.loadBranches(board);
      final Map<String, String> heads = setup.heads(board);
      if (heads.isEmpty()) {
        return page.addObject("problem", "Push an initial commit to a usable source branch, "
            + "then retry.");
      }
      return page.addObject("heads", heads)
          .addObject("testing", saved.testingBranch().orElse("test"))
          .addObject("deployment", saved.deploymentBranch().orElse("rc"))
          .addObject("source", heads.containsKey("main")
              ? "main" : heads.keySet().iterator().next());
    } catch (final GitCheckoutException | GitHubAppException | IOException e) {
      return page.addObject("problem", ACCESS);
    }
  }

  @GetMapping("/review")
  ModelAndView review(@PathVariable String id, @RequestParam String testing,
      @RequestParam String deployment, @RequestParam(defaultValue = "") String newTesting,
      @RequestParam(defaultValue = "") String newDeployment,
      @RequestParam(defaultValue = "") String source, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    final BoardBaseDbo board = board(id);
    try {
      final BranchPlan plan = setup.review(board, testing.isEmpty() ? newTesting : testing,
          deployment.isEmpty() ? newDeployment : deployment, source);
      if (testing.isEmpty() != plan.missing().contains(plan.testing())
          || deployment.isEmpty() != plan.missing().contains(plan.deployment())) {
        throw new IllegalArgumentException("Choose existing branches from the list. "
            + "Use a new name only for a missing branch.");
      }
      new SetupConfirmation(board, plan.confirmation(), plan).offer(session);
      return new ModelAndView("board/setup-confirm").addObject("board", board)
          .addObject("settingsToken", FormToken.forSession(session)).addObject("plan", plan);
    } catch (final IllegalArgumentException e) {
      redirect.addFlashAttribute("setupError", e.getMessage());
    } catch (final GitCheckoutException | GitHubAppException | IOException e) {
      redirect.addFlashAttribute("setupError", ACCESS);
    }
    return new ModelAndView("redirect:/r/{id}/setup");
  }

  @PostMapping
  String save(@PathVariable String id, @RequestParam UUID confirmation,
      @RequestParam(defaultValue = "") String settingsToken, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen board setup.");
    final BoardBaseDbo board = board(id);
    try {
      final BranchPlan plan = SetupConfirmation.take(session, board, confirmation, BranchPlan.class)
          .orElseThrow(() -> new IllegalArgumentException("Review the current branches again."));
      setup.save(board, plan);
      return "redirect:/r/{id}/setup/discovery";
    } catch (final IllegalArgumentException e) {
      redirect.addFlashAttribute("setupError", e.getMessage());
    } catch (final GitCheckoutException | GitHubAppException | IOException e) {
      redirect.addFlashAttribute("setupError", "Could not confirm branch setup. Review the "
          + "remote list before retrying. Check repository access, branch protection and "
          + "write permission for new branches (GitHub Contents read and write).");
    }
    return "redirect:/r/{id}/setup";
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }
}
