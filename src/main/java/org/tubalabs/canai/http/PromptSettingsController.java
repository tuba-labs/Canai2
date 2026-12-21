package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.List;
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
import org.tubalabs.canai.app.prompts.AppPromptService;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.prompts.context.PromptPlaceholderHelp;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.template.PromptReview;
import org.tubalabs.canai.integration.ai.prompts.template.PromptReview.Choice;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplates;
import org.tubalabs.canai.integration.ai.prompts.template.StalePromptReviewException;

@Controller
@RequestMapping({"/settings/prompts", "/r/{id}/settings/prompts"})
@RequiredArgsConstructor
class PromptSettingsController {
  private final AppPromptService app;
  private final BoardBaseService boards;
  private final BoardPromptManager prompts;
  private final PromptCatalog catalog;
  private final BoardSettingsManager settings;
  private final PromptContracts contracts;
  private final PromptPlaceholderHelp placeholderHelp;

  @GetMapping
  ModelAndView open(@PathVariable(required = false) String id,
      @RequestParam(required = false) PromptType type, HttpSession session) throws IOException {
    return editor(scope(id), type, session);
  }

  @PostMapping
  ModelAndView apply(@PathVariable(required = false) String id, @RequestParam PromptType type,
      @RequestParam String revision, @RequestParam Choice choice,
      @RequestParam(defaultValue = "") String text,
      @RequestParam(defaultValue = "") String settingsToken, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen prompt settings.");
    final Scope scope = scope(id);
    requireRegistered(type);
    try {
      scope.templates().apply(type, revision, choice, text);
    } catch (final StalePromptReviewException | IllegalArgumentException e) {
      final ModelAndView page = editor(scope, type, session)
          .addObject("promptError", e.getMessage());
      page.setStatus(e instanceof StalePromptReviewException
          ? HttpStatus.CONFLICT : HttpStatus.BAD_REQUEST);
      if (choice == Choice.SAVE) {
        page.addObject("editorText", text);
      }
      return page;
    }
    redirect.addAttribute("type", type);
    redirect.addFlashAttribute("promptSaved", true);
    return new ModelAndView("redirect:" + scope.settingsPath() + "/prompts");
  }

  private ModelAndView editor(Scope scope, PromptType requested, HttpSession session)
      throws IOException {
    final List<PromptType> updates = scope.templates().updates();
    final PromptType type = requested != null ? requested
        : (updates.isEmpty() ? catalog.types() : updates).getFirst();
    requireRegistered(type);
    final PromptReview review = scope.templates().review(type);
    return new ModelAndView("prompt-settings")
        .addObject("board", scope.board())
        .addObject("settingsPath", scope.settingsPath())
        .addObject("settingsToken", FormToken.forSession(session))
        .addObject("prompts", catalog.types().stream().map(catalog::definition).toList())
        .addObject("placeholders", placeholderHelp.forType(type))
        .addObject("sharedInstructions", catalog.instructions(type,
            scope.board() == null || settings.boardOverrides(scope.board()).showWhip()))
        .addObject("answerPreview", contracts.preview(catalog.definition(type).reply()))
        .addObject("updates", updates)
        .addObject("review", review)
        .addObject("hasOverride", review.overrideText().isPresent())
        .addObject("reviewedDefault", review.reviewedDefault().orElse(null))
        .addObject("editorText", review.editorText());
  }

  private Scope scope(String id) throws IOException {
    if (id == null) {
      return new Scope(app, null, "/settings");
    }
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    return new Scope(prompts.forBoard(board).templates(), board, "/r/" + board.id() + "/settings");
  }

  private void requireRegistered(PromptType type) {
    if (!catalog.types().contains(type)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown prompt");
    }
  }

  private record Scope(PromptTemplates templates, BoardBaseDbo board, String settingsPath) {
  }
}
