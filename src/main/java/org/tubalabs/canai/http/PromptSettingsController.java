package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Collectors;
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
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.prompts.context.PromptPlaceholderHelp;
import org.tubalabs.canai.http.permissions.AgentPermissions;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptUsage;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.template.PromptReview;
import org.tubalabs.canai.integration.ai.prompts.template.PromptReview.Choice;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplates;
import org.tubalabs.canai.integration.ai.prompts.template.StalePromptReviewException;

@Controller
@RequestMapping({"/settings", "/r/{id}/settings"})
@RequiredArgsConstructor
class PromptSettingsController {
  private final AppPromptService app;
  private final BoardBaseService boards;
  private final BoardPromptManager prompts;
  private final PromptCatalog catalog;
  private final BoardSettingsManager settings;
  private final PromptContracts contracts;
  private final PromptPlaceholderHelp placeholderHelp;
  private final AgentPermissions permissions;

  @GetMapping("/permissions")
  ModelAndView permissions(@PathVariable(required = false) String id,
      @RequestParam(required = false) PromptType type, HttpSession session) throws IOException {
    final List<PromptType> operations = catalog.operations();
    final PromptType selected = type == null ? operations.getFirst() : type;
    if (!operations.contains(selected)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "A fragment has no permissions");
    }
    final Scope scope = scope(id);
    final ModelAndView page = page("agent-permissions", scope, selected, operations);
    if (scope.board() != null) {
      page.addObject("settingsToken", FormToken.forSession(session));
      try {
        page.addObject("yolo", settings.yolo(scope.board()));
      } catch (final IOException e) {
        page.addObject("yoloError", "Could not load YOLO settings. Check the saved configuration.");
      }
    }
    return page;
  }

  @GetMapping("/prompts")
  ModelAndView open(@PathVariable(required = false) String id,
      @RequestParam(required = false) PromptType type, HttpSession session) throws IOException {
    return editor(scope(id), type, session);
  }

  @PostMapping("/prompts")
  ModelAndView apply(@PathVariable(required = false) String id, @RequestParam PromptType type,
      @RequestParam String revision, @RequestParam Choice choice,
      @RequestParam(defaultValue = "") String text,
      @RequestParam(defaultValue = "") String settingsToken, HttpSession session,
      HttpServletRequest request, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen prompt settings.");
    final Scope scope = scope(id);
    requireRegistered(type);
    if (scope.board() == null && PromptUsage.requiresLocalEdit(type)
        && !LocalRequest.direct(request)) {
      throw new ActionForbidden("Change app prompts used by YOLO directly on the server.");
    }
    try {
      templates(scope).apply(type, revision, choice, text);
    } catch (final StalePromptReviewException | IllegalArgumentException e) {
      final ModelAndView page = editor(scope, type, session)
          .addObject("promptError", e.getMessage());
      page.setStatus(e instanceof StalePromptReviewException
          ? HttpStatus.CONFLICT : HttpStatus.BAD_REQUEST);
      if (choice == Choice.SAVE) {
        page.addObject("editorText", text);
        if (e instanceof IllegalArgumentException) {
          page.addObject("promptField", "text");
        }
      }
      return page;
    }
    redirect.addAttribute("type", type);
    redirect.addFlashAttribute("promptSaved", true);
    return new ModelAndView("redirect:" + scope.settingsPath() + "/prompts");
  }

  private ModelAndView editor(Scope scope, PromptType requested, HttpSession session)
      throws IOException {
    final PromptTemplates templates = templates(scope);
    final List<PromptType> updates = templates.updates();
    final PromptType type = requested != null ? requested
        : (updates.isEmpty() ? catalog.types() : updates).getFirst();
    requireRegistered(type);
    final PromptReview review = templates.review(type);
    final ModelAndView page = page("prompt-settings", scope, type, catalog.types())
        .addObject("groups", catalog.types().stream().collect(Collectors.groupingBy(
            PromptType::group, LinkedHashMap::new, Collectors.toList())))
        .addObject("settingsToken", FormToken.forSession(session))
        .addObject("placeholders", placeholderHelp.forType(type))
        .addObject("updates", updates)
        .addObject("review", review)
        .addObject("hasOverride", review.overrideText().isPresent())
        .addObject("reviewedDefault", review.reviewedDefault().orElse(null))
        .addObject("editorText", review.editorText());
    if (type.fragment()) {
      page.addObject("consumers", catalog.operations().stream()
          .filter(operation -> PromptUsage.parts(operation).containsKey(type)).toList())
          .addObject("localEdit", scope.board() == null && PromptUsage.requiresLocalEdit(type));
    } else {
      final BoardSettingsDbo defaults = scope.board() == null
          ? settings.loadAppDefaults() : settings.boardOverrides(scope.board());
      page.addObject("answerPreview", contracts.preview(catalog.definition(type).reply()));
      try {
        page.addObject("sharedInstructions", new PromptPreview(templates, defaults).parts(type));
      } catch (final IllegalArgumentException invalid) {
        // An externally edited template can still be opened for repair.
        page.addObject("previewError", invalid.getMessage());
      }
    }
    return page;
  }

  private ModelAndView page(String view, Scope scope, PromptType type, List<PromptType> types) {
    final ModelAndView page = new ModelAndView(view)
        .addObject("board", scope.board())
        .addObject("settingsPath", scope.settingsPath())
        .addObject("prompts", types.stream().map(catalog::definition).toList())
        .addObject("activity", type);
    if (catalog.definition(type).replyKind().isPresent()) {
      page.addObject("permissions", permissions.describe(type, scope.board()));
    }
    return page;
  }

  private PromptTemplates templates(Scope scope) throws IOException {
    return scope.board() == null ? app : prompts.forBoard(scope.board()).templates();
  }

  private Scope scope(String id) throws IOException {
    if (id == null) {
      return new Scope(null, "/settings");
    }
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    return new Scope(board, "/r/" + board.id() + "/settings");
  }

  private void requireRegistered(PromptType type) {
    if (!catalog.types().contains(type)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown prompt");
    }
  }

  private record Scope(BoardBaseDbo board, String settingsPath) {
  }
}
