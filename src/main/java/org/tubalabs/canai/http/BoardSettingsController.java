package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardCaches;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.codebase.CodebaseMemory;
import org.tubalabs.canai.app.context.RepositoryContexts;
import org.tubalabs.canai.app.dream.DreamAssignment;
import org.tubalabs.canai.app.dream.DreamReports;
import org.tubalabs.canai.app.health.HealthReviews;
import org.tubalabs.canai.app.settings.BoardProjectTrust;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.BoardSettingsManager.Section;
import org.tubalabs.canai.app.settings.ContextSettingsDbo;
import org.tubalabs.canai.app.settings.DreamApprovalDbo;
import org.tubalabs.canai.app.settings.DreamJobsDbo;
import org.tubalabs.canai.app.settings.HealthSettingsDbo;
import org.tubalabs.canai.app.settings.appearance.BoardAppearanceService;
import org.tubalabs.canai.app.settings.appearance.BoardTheme;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.ticket.health.HealthCheck;
import org.tubalabs.canai.http.mcp.BoardTools;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

@Controller
@RequestMapping("/r/{id}/settings")
@RequiredArgsConstructor
@Slf4j
class BoardSettingsController {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final BoardProjectTrust trust;
  private final BoardCaches caches;
  private final BoardAppearanceService appearance;
  private final HarnessRegistry harnesses;
  private final BoardTools tools;
  private final JobRows jobRows;
  private final CodebaseMemory codebase;
  private final HealthReviews health;
  private final BoardMemoryManager memories;
  private final DreamReports dreams;
  private final RepositoryContexts contexts;

  @PostMapping("/codex-trust")
  String projectTrust(@PathVariable String id, @RequestParam boolean grant,
      @RequestParam(defaultValue = "") String settingsToken, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Board settings.");
    if (!trust.change(findBoard(id), grant)) {
      redirect.addFlashAttribute("trustFailed", true);
    }
    return "redirect:/r/{id}/settings#codex-trust";
  }

  @PostMapping("/context")
  ModelAndView context(@PathVariable String id,
      @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam ContextSettingsDbo.Detail detail, @RequestParam String tokens,
      @RequestParam(defaultValue = "false") boolean reset,
      HttpSession session) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Board settings.");
    final BoardBaseDbo board = findBoard(id);
    try {
      settings.saveContext(board, detail, reset
          ? ContextSettingsDbo.DEFAULT_BYTES : Integer.parseInt(tokens));
      return new ModelAndView("redirect:/r/{id}/settings#codebase");
    } catch (final IllegalArgumentException invalid) {
      final ModelAndView page = settings(id, session);
      page.setStatus(HttpStatus.BAD_REQUEST);
      return page.addObject("savedTab", "codebase").addObject("contextDetail", detail.name())
          .addObject("contextTokens", tokens).addObject("contextError", true);
    }
  }

  @PostMapping("/prompt-warning")
  ModelAndView warning(@PathVariable String id,
      @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam String warningBytes, HttpSession session) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Board settings.");
    final BoardBaseDbo board = findBoard(id);
    try {
      settings.warningBytes(board, Integer.parseInt(warningBytes));
      return new ModelAndView("redirect:/r/{id}/settings#codebase");
    } catch (final IllegalArgumentException invalid) {
      final ModelAndView page = settings(id, session);
      page.setStatus(HttpStatus.BAD_REQUEST);
      return page.addObject("savedTab", "codebase").addObject("warningBytes", warningBytes)
          .addObject("warningError", true);
    }
  }

  @PostMapping("/codebase")
  String codebase(@PathVariable String id, @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam boolean enabled, HttpSession session) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Board settings.");
    codebase.enable(findBoard(id), enabled);
    return "redirect:/r/{id}/settings#codebase";
  }

  @GetMapping
  ModelAndView settings(@PathVariable("id") String id, HttpSession session) throws IOException {
    final BoardBaseDbo board = findBoard(id);
    final ModelAndView page = settingsPage(board, session, HttpStatus.OK);
    try {
      final BoardSettingsForm form = BoardSettingsForm.from(settings.loadActualSettings(board));
      page.addObject("settingsForm", form).addObject("savedTestingBranch", form.testingBranch());
    } catch (final IOException e) {
      log.error("Could not load settings for board {}", id, e);
      page.setStatus(HttpStatus.INTERNAL_SERVER_ERROR);
      page.addObject("settingsError", "Could not load board settings.");
      page.addObject("settingsReadFailed", true);
    }
    return page;
  }

  @PostMapping("/configuration")
  String confirm(@PathVariable String id, @RequestParam String revision,
      @RequestParam boolean accept, @RequestParam(defaultValue = "") String settingsToken,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Board settings.");
    final BoardBaseDbo board = findBoard(id);
    try {
      settings.confirmConfiguration(board, revision, accept);
    } catch (final IOException | IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,
          "Configuration changed or is invalid. Review Board settings again.", e);
    }
    redirect.addFlashAttribute("configurationSaved", accept
        ? "Reviewed configuration applied." : "Sharing notice acknowledged.");
    return "redirect:/r/{id}/settings";
  }

  @PostMapping("/appearance")
  ModelAndView saveAppearance(@PathVariable String id,
      @ModelAttribute("settingsForm") BoardSettingsForm form, BindingResult binding,
      @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam Optional<String> configurationRevision,
      @RequestParam(defaultValue = "") String theme,
      @RequestParam(defaultValue = "false") boolean autoHideNeedsInput,
      @RequestParam(defaultValue = "false") boolean autoHideRunning,
      @RequestParam(defaultValue = "false") boolean removeImage,
      @RequestParam(required = false) MultipartFile tabImage,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Board settings.");
    final BoardBaseDbo board = findBoard(id);
    // Older Appearance forms submit neither layout control.
    if (!binding.hasErrors() && form.runningPlacement() == null && form.showWhip() != null) {
      binding.rejectValue("runningPlacement", "required");
    }
    if (binding.hasErrors()) {
      return saveError(board, session, HttpStatus.BAD_REQUEST, Section.LAYOUT);
    }
    try (final InputStream input = tabImage == null
        ? InputStream.nullInputStream() : tabImage.getInputStream()) {
      if (tabImage != null && tabImage.isEmpty() && tabImage.getOriginalFilename() != null
          && !tabImage.getOriginalFilename().isEmpty()) {
        throw new InvalidSetting("tabImage", "Choose a non-empty tab image.");
      }
      final Optional<BoardSettingsDbo> layout = Optional.ofNullable(form.runningPlacement())
          .map(placement -> BoardSettingsDbo.builder().runningPlacement(Optional.of(placement))
              .showWhip(Boolean.TRUE.equals(form.showWhip())).build());
      synchronized (settings.branchLock(board)) {
        checkRevision(board, configurationRevision);
        appearance.save(board, BoardTheme.parse(theme), autoHideNeedsInput, autoHideRunning,
            removeImage, input, layout);
      }
    } catch (final IllegalArgumentException e) {
      return appearanceError(id, session, HttpStatus.BAD_REQUEST, e.getMessage())
          .addObject("appearanceField", InvalidSetting.fieldOf(e).orElse(null));
    } catch (final IOException e) {
      log.error("Could not save appearance for {}", id, e);
      return appearanceError(id, session, HttpStatus.INTERNAL_SERVER_ERROR,
          "Could not save board appearance.");
    }
    redirect.addFlashAttribute("appearanceSaved", true);
    redirect.addFlashAttribute("savedTab", "appearance");
    return new ModelAndView("redirect:/r/{id}/settings#appearance");
  }

  private ModelAndView appearanceError(String id, HttpSession session, HttpStatus status,
      String message) throws IOException {
    final ModelAndView page = settings(id, session);
    page.setStatus(status);
    return page.addObject("appearanceError", message);
  }

  @PostMapping("/health")
  ModelAndView saveHealth(@PathVariable String id,
      @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam(defaultValue = "false") boolean enabled,
      @RequestParam String start, @RequestParam String end, @RequestParam String budget,
      @RequestParam Optional<Set<HealthCheck>> checks, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Board settings.");
    final BoardBaseDbo board = findBoard(id);
    try {
      settings.saveHealth(board, new HealthSettingsDbo(board.gitPath(), enabled, start, end,
          Integer.parseInt(budget), checks.orElse(Set.of())));
    } catch (final IllegalArgumentException e) {
      return healthError(id, session, e instanceof NumberFormatException
          ? "Enter a whole number of investigation runs." : e.getMessage())
          .addObject("healthField", e instanceof NumberFormatException ? "budget"
              : InvalidSetting.fieldOf(e).orElse(null));
    }
    redirect.addFlashAttribute("healthSaved", true);
    return new ModelAndView("redirect:/r/{id}/settings#dreaming");
  }

  @PostMapping("/health/run")
  ModelAndView startHealth(@PathVariable String id,
      @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam Optional<Long> resume, HttpSession session) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Board settings.");
    try {
      return new ModelAndView("redirect:/r/{id}/tickets/"
          + health.start(findBoard(id), resume).value());
    } catch (final IllegalArgumentException | IllegalStateException e) {
      return healthError(id, session, e.getMessage()).addObject("healthRunFailed", true);
    }
  }

  private ModelAndView healthError(String id, HttpSession session, String message)
      throws IOException {
    final ModelAndView page = settings(id, session);
    page.setStatus(HttpStatus.BAD_REQUEST);
    return page.addObject("healthError", message);
  }

  @PostMapping("/permissions/yolo")
  String saveYolo(@PathVariable String id, @RequestParam PromptType type,
      @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam(defaultValue = "false") boolean yoloEnabled,
      @RequestParam(defaultValue = "false") boolean yoloPlanning,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Agent permissions.");
    final BoardBaseDbo board = findBoard(id);
    try {
      settings.saveYolo(board, yoloEnabled, yoloPlanning);
      redirect.addFlashAttribute("yoloSaved", true);
    } catch (final IOException e) {
      log.error("Could not save YOLO settings for board {}", id, e);
      redirect.addFlashAttribute("draftEnabled", yoloEnabled);
      if (yoloEnabled) {
        redirect.addFlashAttribute("draftPlanning", yoloPlanning);
      }
      redirect.addFlashAttribute("yoloError", "Could not save YOLO settings.");
    }
    redirect.addAttribute("type", type);
    return "redirect:/r/{id}/settings/permissions#yolo-title";
  }

  @PostMapping("/dreaming")
  ModelAndView saveDreaming(@PathVariable String id,
      @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam(defaultValue = "false") boolean enabled,
      @RequestParam String start, @RequestParam String end,
      @RequestParam(defaultValue = "false") boolean manualProducts,
      @RequestParam(defaultValue = "false") boolean manualLessons,
      @RequestParam(defaultValue = "false") boolean deletions,
      @RequestParam(defaultValue = "false") boolean approvalChoices,
      @RequestParam(defaultValue = "false") boolean scheduleChoices,
      @RequestParam(defaultValue = "false") boolean changesOnly,
      @RequestParam Optional<Set<DreamAssignment>> scheduledJobs,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Board settings.");
    final BoardBaseDbo board = findBoard(id);
    final Set<DreamAssignment> selected = scheduledJobs.orElse(Set.of());
    final DreamJobsDbo jobs = scheduleChoices ? new DreamJobsDbo(
        selected.contains(DreamAssignment.DISCOVER), selected.contains(DreamAssignment.CLEAN_UP),
        selected.contains(DreamAssignment.ORGANIZE), changesOnly) : settings.dreaming(board).jobs();
    final DreamApprovalDbo approval = new DreamApprovalDbo(approvalChoices && !manualProducts,
        approvalChoices && !manualLessons, approvalChoices && deletions);
    try {
      settings.saveDreaming(board, enabled, start, end, approval, jobs);
    } catch (final IllegalArgumentException e) {
      final ModelAndView page = settings(id, session);
      page.setStatus(HttpStatus.BAD_REQUEST);
      return page.addObject("dream", java.util.Map.of("start", start, "end", end,
          "enabled", enabled, "approval", approval, "jobs", jobs))
          .addObject("dreamError", e.getMessage())
          .addObject("dreamField", InvalidSetting.fieldOf(e).orElse(null));
    }
    redirect.addFlashAttribute("dreamSaved", true);
    return new ModelAndView("redirect:/r/{id}/settings#dreaming");
  }

  @PostMapping("/caching/empty")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void emptyCache(@PathVariable String id, @RequestParam String cache,
      @RequestParam(defaultValue = "") String settingsToken, HttpSession session)
      throws IOException {
    FormToken.require(session, settingsToken, "Reopen Board settings.");
    final BoardBaseDbo board = findBoard(id);
    try {
      caches.empty(board, cache);
    } catch (final IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot empty cache.", e);
    }
  }

  @PostMapping("/caching")
  ModelAndView saveCaching(@PathVariable String id,
      @RequestParam Optional<String> configurationRevision,
      @RequestParam(defaultValue = "false") boolean manualProblems,
      @RequestParam(defaultValue = "") String settingsToken, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Board settings.");
    final BoardBaseDbo board = findBoard(id);
    try {
      synchronized (settings.branchLock(board)) {
        checkRevision(board, configurationRevision);
        settings.saveManualProblems(board, manualProblems);
      }
    } catch (final IllegalArgumentException e) {
      return cacheError(id, session, manualProblems, HttpStatus.BAD_REQUEST, e.getMessage());
    } catch (final IOException e) {
      log.error("Could not save cache settings for board {}", id, e);
      return cacheError(id, session, manualProblems, HttpStatus.INTERNAL_SERVER_ERROR,
          "Could not save cache settings.");
    }
    redirect.addFlashAttribute("cachingSaved", true);
    return new ModelAndView("redirect:/r/{id}/settings#caching");
  }

  private ModelAndView cacheError(String id, HttpSession session, boolean manual,
      HttpStatus status, String message) throws IOException {
    final ModelAndView page = settings(id, session);
    page.setStatus(status);
    return page.addObject("manualProblems", manual).addObject("cacheError", message);
  }

  @PostMapping
  ModelAndView saveSettings(
      @PathVariable("id") String id,
      @ModelAttribute("settingsForm") BoardSettingsForm form,
      BindingResult binding,
      @RequestParam(name = "settingsToken", defaultValue = "") String token,
      @RequestParam Optional<String> configurationRevision,
      @RequestParam(defaultValue = "ALL") Section section,
      HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reopen Board settings.");
    final BoardBaseDbo board = findBoard(id);
    final Integer poolSize = form.workspacePoolSize();
    if (poolSize != null && (poolSize < 0 || poolSize > BoardSettingsManager.MAX_PARALLELISM)) {
      binding.rejectValue("workspacePoolSize", "outOfRange");
    }
    final Integer reserved = form.reservedWorkers();
    if (reserved != null && (reserved < 0 || reserved > BoardSettingsManager.MAX_PARALLELISM)) {
      binding.rejectValue("reservedWorkers", "outOfRange");
    }
    if (section == Section.LAYOUT && !binding.hasErrors() && form.runningPlacement() == null) {
      binding.rejectValue("runningPlacement", "required");
    }
    if (binding.hasErrors()) {
      final boolean layoutError = binding.hasFieldErrors("runningPlacement")
          || binding.hasFieldErrors("showWhip");
      final Section invalid = section == Section.ALL && layoutError ? Section.LAYOUT : section;
      return saveError(board, session, HttpStatus.BAD_REQUEST, invalid);
    }
    try {
      synchronized (settings.branchLock(board)) {
        checkRevision(board, configurationRevision);
        settings.saveBoardSettings(board, form.toSettings(true), section);
      }
    } catch (final IllegalArgumentException e) {
      return saveError(board, session, HttpStatus.BAD_REQUEST, section)
          .addObject("settingsError", e.getMessage())
          .addObject("settingsField", InvalidSetting.fieldOf(e).orElse(null));
    } catch (final IOException e) {
      log.error("Could not save settings for board {}", id, e);
      return saveError(board, session, HttpStatus.INTERNAL_SERVER_ERROR, section)
          .addObject("settingsError", "Could not save board settings.");
    }
    redirect.addFlashAttribute("settingsSaved", true);
    final String tab = settingsTab(section);
    redirect.addFlashAttribute("savedTab", tab);
    return new ModelAndView("redirect:/r/{id}/settings" + (tab.equals("general") ? "" : "#" + tab));
  }

  private void checkRevision(BoardBaseDbo board, Optional<String> revision) throws IOException {
    if (revision.isPresent()
        && !settings.configuration(board).review().revision().equals(revision.get())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,
          "Board settings changed. Keep your edits and compare with the latest values.");
    }
  }

  private static String settingsTab(Section section) {
    return switch (section) {
      case ALL, GENERAL -> "general";
      case DEFAULTS -> "board-defaults";
      case LAYOUT -> "appearance";
    };
  }

  private ModelAndView saveError(BoardBaseDbo board, HttpSession session, HttpStatus status,
      Section section) throws IOException {
    final ModelAndView page = settingsPage(board, session, status)
        .addObject("editedTab", settingsTab(section));
    try {
      return page.addObject("savedForm", BoardSettingsForm.from(settings.loadActualSettings(board)));
    } catch (final IOException e) {
      log.warn("Could not reload settings for board {}", board.id(), e);
      return page.addObject("settingsReadFailed", true)
          .addObject("settingsError", "Could not load board settings.");
    }
  }

  private BoardBaseDbo findBoard(String id) throws IOException {
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }

  private ModelAndView settingsPage(BoardBaseDbo board, HttpSession session, HttpStatus status)
      throws IOException {
    final ContextSettingsDbo context = settings.context(board);
    final ModelAndView page = new ModelAndView("board/settings", status)
        .addObject("contextDetail", context.detail().name())
        .addObject("contextTokens", context.tokens())
        .addObject("contextCoverage", contexts.coverage(board, context))
        .addObject("warningBytes", context.warningBytes())
        .addObject("board", board)
        .addObject("boardThemes", BoardTheme.values())
        .addObject("codebase", codebase.status(board))
        .addObject("yolo", settings.yolo(board))
        .addObject("dream", settings.dreaming(board))
        .addObject("dreamJobs", DreamAssignment.values())
        .addObject("dreamNotice", dreams.notice(board))
        .addObject("today", LocalDate.now())
        .addObject("dreamCategories", List.of())
        .addObject("health", settings.health(board))
        .addObject("healthGroups", HealthCheck.groups())
        .addObject("healthTicket", health.displayed(board).orElse(null))
        .addObject("zone", ZoneId.systemDefault().getId())
        .addObject("trustState", trust.state(board).name())
        .addObject("trustHelp", BoardProjectTrust.HELP)
        .addObject("mcpCatalog", tools.catalog(board))
        .addObject("checkoutPath", boards.checkoutDirectory(board).toString())
        .addObject("settingsToken", FormToken.forSession(session))
        .addObject("harnesses", harnesses.all())
        .addObject("modelsByHarness", harnesses.modelsByHarness());
    try {
      page.addObject("configuration", settings.configuration(board).review());
      final boolean disabled = settings.knowledgeDisabled(board);
      page.addObject("manualProblems", settings.manualProblems(board))
          .addObject("knowledgeDisabled", disabled)
          .addObject("jobs", jobRows.list(board, disabled));
      page.addObject("appDefaults",
          BoardSettingsForm.from(Optional.of(settings.loadAppDefaults())));
    } catch (final IOException e) {
      log.error("Could not load app board defaults", e);
      page.addObject("appDefaultsError", "Could not load app defaults.");
    }
    try {
      page.addObject("dreamCategories", memories.forBoard(board).listCategories());
    } catch (final IOException | RuntimeException failure) {
      log.warn("Cannot list Dreaming categories for {}", board.id(), failure);
      page.addObject("categoriesUnavailable", true);
    }
    return page;
  }
}
