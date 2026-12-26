package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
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
import org.tubalabs.canai.integration.git.GitBranchSetup.Listing;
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
  ModelAndView branches(@PathVariable String id, Model model) throws IOException {
    final BoardBaseDbo board = board(id);
    final ModelAndView page = new ModelAndView("board/setup").addObject("board", board);
    try {
      final BoardBranches saved = settings.loadBranches(board);
      final Listing listing = setup.list(board);
      if (listing.emptyRemote()) {
        return page.addObject("emptyRemote", true);
      }
      final Map<String, String> heads = listing.heads();
      if (heads.isEmpty()) {
        return page.addObject("problem", "Push an initial commit to a usable source branch, "
            + "then retry.");
      }
      final String testing = saved.testingBranch().orElse("test");
      final String source = heads.containsKey("main") ? "main" : heads.keySet().iterator().next();
      final Selection draft = model.getAttribute("branchDraft") instanceof Selection selection
          ? selection : new Selection(testing, "", source);
      final boolean existing = heads.containsKey(draft.testing());
      return page.addObject("heads", heads).addObject("testing", existing ? draft.testing() : "")
          .addObject("newTesting", !existing && !draft.testing().isEmpty()
              ? draft.testing() : draft.newTesting())
          .addObject("source", heads.containsKey(draft.source()) ? draft.source() : source);
    } catch (final GitCheckoutException | GitHubAppException | IOException e) {
      return page.addObject("problem", ACCESS);
    }
  }

  @GetMapping("/initialize")
  ModelAndView initialize(@PathVariable String id, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    final BoardBaseDbo board = board(id);
    try {
      return preview(board, setup.reviewInitialization(board), session);
    } catch (final IllegalArgumentException e) {
      redirect.addFlashAttribute("setupError", e.getMessage());
    } catch (final GitCheckoutException | GitHubAppException | IOException e) {
      redirect.addFlashAttribute("setupError", ACCESS);
    }
    return new ModelAndView("redirect:/r/{id}/setup");
  }

  @GetMapping("/review")
  ModelAndView review(@PathVariable String id, @RequestParam String testing,
      @RequestParam(defaultValue = "") String newTesting,
      @RequestParam(defaultValue = "") String source, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    final BoardBaseDbo board = board(id);
    try {
      final BranchPlan plan = setup.review(board, testing.isEmpty() ? newTesting : testing, source);
      if (testing.isEmpty() != plan.missing().contains(plan.testing())) {
        throw new IllegalArgumentException("Choose existing branches from the list. "
            + "Use a new name only for a missing branch.");
      }
      return preview(board, plan, session);
    } catch (final IllegalArgumentException e) {
      redirect.addFlashAttribute("setupError", e.getMessage());
      redirect.addFlashAttribute("setupField", e instanceof BranchPlan.UnavailableSource
          ? "source" : testing.isEmpty() ? "newTesting" : "testing");
    } catch (final GitCheckoutException | GitHubAppException | IOException e) {
      redirect.addFlashAttribute("setupError", ACCESS);
    }
    redirect.addFlashAttribute("branchDraft", new Selection(testing, newTesting, source));
    return new ModelAndView("redirect:/r/{id}/setup");
  }

  private ModelAndView preview(BoardBaseDbo board, BranchPlan plan, HttpSession session) {
    new SetupConfirmation(board, plan.confirmation(), plan).offer(session);
    return new ModelAndView("board/setup-confirm").addObject("board", board)
        .addObject("settingsToken", FormToken.forSession(session)).addObject("plan", plan);
  }

  @PostMapping
  String save(@PathVariable String id, @RequestParam UUID confirmation,
      @RequestParam(defaultValue = "") String settingsToken, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen board setup.");
    final BoardBaseDbo board = board(id);
    final Optional<BranchPlan> reviewed =
        SetupConfirmation.take(session, board, confirmation, BranchPlan.class);
    try {
      final BranchPlan plan = reviewed
          .orElseThrow(() -> new IllegalArgumentException("Review the current branches again."));
      setup.save(board, plan);
      return "redirect:/r/{id}/setup/discovery";
    } catch (final IllegalArgumentException e) {
      redirect.addFlashAttribute("setupError", e.getMessage());
    } catch (final GitCheckoutException | GitHubAppException | IOException e) {
      final String recovery = reviewed.filter(BranchPlan::initialize).isPresent()
          ? "A push may have succeeded or another writer may have created branches. "
              + "Refresh the remote list before trying again. If main and test exist, check their "
              + "commits and select the existing test branch. You can resume on this board."
          : "Review the remote list before retrying.";
      redirect.addFlashAttribute("setupError", "Could not confirm branch setup. Check repository "
          + "access, branch protection and write permission (GitHub Contents read and write). "
          + recovery);
    }
    reviewed.filter(plan -> !plan.initialize()).ifPresent(plan ->
        redirect.addFlashAttribute("branchDraft", plan.missing().isEmpty()
            ? new Selection(plan.testing(), "", plan.source())
            : new Selection("", plan.testing(), plan.source())));
    return "redirect:/r/{id}/setup";
  }

  private record Selection(String testing, String newTesting, String source) {
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }
}
