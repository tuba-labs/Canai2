package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.restart.WorkSettingsDbo;
import org.tubalabs.canai.app.restart.WorkSettingsService;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.submission.AppPromptWarnings;
import org.tubalabs.canai.board.CacheLifetimesDbo;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.ai.codex.CodexCliSettingsDbo;
import org.tubalabs.canai.integration.ai.codex.CodexCliSettingsService;

@Controller
@RequiredArgsConstructor
@Slf4j
class CanaiController {
  private static final String BOARD_DEFAULTS = "board-defaults";
  private static final String HARNESSES = "harnesses";
  private final AppSettingsPage page;
  private final AppPromptWarnings appWarnings;
  private final WorkSettingsService work;
  private final BoardSettingsManager settings;
  private final CodexCliSettingsService codexSettings;

  @GetMapping("/settings")
  ModelAndView settings(HttpSession session, Model model) {
    return page.render(session, model, HttpStatus.OK, BOARD_DEFAULTS);
  }

  @PostMapping("/settings/prompt-warning")
  ModelAndView promptWarning(@RequestParam(defaultValue = "") String settingsToken,
      @RequestParam(defaultValue = "") String appBytes, @RequestParam(required = false) UUID ignore,
      HttpSession session, Model model) throws IOException {
    FormToken.require(session, settingsToken, "Reopen App settings.");
    if (ignore != null) {
      appWarnings.ignore(ignore);
    } else {
      try {
        appWarnings.threshold(Integer.parseInt(appBytes));
      } catch (final IllegalArgumentException invalid) {
        return page.render(session, model, HttpStatus.BAD_REQUEST, HARNESSES)
            .addObject("appBytes", appBytes)
            .addObject("appBytesError", "Enter a whole number from 1 to 2147483647.");
      }
    }
    return new ModelAndView("redirect:/settings#harnesses");
  }

  @PostMapping("/settings/caching")
  ModelAndView saveCaching(@RequestParam(defaultValue = "") String settingsToken,
      @ModelAttribute("cacheForm") CacheForm form, BindingResult binding,
      HttpSession session, Model model, RedirectAttributes redirect) {
    FormToken.require(session, settingsToken, "Reopen App settings.");
    final Optional<CacheLifetimesDbo> values = form.parse(binding);
    if (values.isEmpty()) {
      return page.render(session, model, HttpStatus.BAD_REQUEST, "caching");
    }
    try {
      settings.saveCacheLifetimes(values.orElseThrow());
    } catch (final IOException e) {
      log.error("Could not save cache intervals", e);
      return page.render(session, model, HttpStatus.INTERNAL_SERVER_ERROR, "caching")
          .addObject("cacheError", "Could not save cache intervals.");
    }
    redirect.addFlashAttribute("cachingSaved", true);
    return new ModelAndView("redirect:/settings#caching");
  }

  @PostMapping("/settings/work")
  ModelAndView saveWork(@RequestParam(defaultValue = "") String settingsToken,
      @RequestParam boolean paused, @RequestParam(defaultValue = "false") boolean enableOnStart,
      @RequestParam(defaultValue = "") String reason, HttpSession session, Model model) {
    FormToken.require(session, settingsToken, "Reopen App settings.");
    try {
      work.save(new WorkSettingsDbo(paused, enableOnStart, reason));
    } catch (final IllegalArgumentException e) {
      return page.render(session, model, HttpStatus.BAD_REQUEST, BOARD_DEFAULTS)
          .addObject("workError", e.getMessage()).addObject("workField", "reason");
    } catch (final IOException e) {
      log.error("Could not save ticket scheduling", e);
      return page.render(session, model, HttpStatus.INTERNAL_SERVER_ERROR, BOARD_DEFAULTS)
          .addObject("workError", "Could not save ticket scheduling.");
    }
    return new ModelAndView("redirect:/settings#board-defaults");
  }

  @PostMapping("/settings/board-defaults")
  ModelAndView saveBoardDefaults(
      @ModelAttribute("settingsForm") BoardSettingsForm form,
      BindingResult binding,
      @RequestParam(name = "settingsToken", defaultValue = "") String token,
      HttpSession session,
      Model model,
      RedirectAttributes redirect) {
    FormToken.require(session, token, "Reopen App settings.");
    if (binding.hasErrors()) {
      return page.render(session, model, HttpStatus.BAD_REQUEST, BOARD_DEFAULTS);
    }
    try {
      settings.saveAppSettings(form.toSettings(false));
    } catch (final IllegalArgumentException e) {
      return page.render(session, model, HttpStatus.BAD_REQUEST, BOARD_DEFAULTS)
          .addObject("settingsError", e.getMessage())
          .addObject("settingsField", InvalidSetting.fieldOf(e).orElse(null));
    } catch (final IOException e) {
      log.error("Could not save app board defaults", e);
      return page.render(session, model, HttpStatus.INTERNAL_SERVER_ERROR, BOARD_DEFAULTS)
          .addObject("settingsError", "Could not save board defaults.");
    }
    redirect.addFlashAttribute("settingsSaved", true);
    return new ModelAndView("redirect:/settings#board-defaults");
  }

  @PostMapping("/settings/codex")
  ModelAndView saveCodexSettings(
      @RequestParam(name = "codexExecutable", defaultValue = "") String executable,
      @RequestParam(name = "codexRunTimeoutSeconds", required = false) String timeout,
      @RequestParam(name = "settingsToken", defaultValue = "") String token,
      HttpSession session,
      Model model,
      RedirectAttributes redirect) {
    FormToken.require(session, token, "Reopen App settings.");
    try {
      final String command = executable.isBlank() ? null : executable.strip();
      final Integer seconds = timeout == null || timeout.isBlank() ? null
          : Integer.valueOf(timeout.strip());
      codexSettings.saveCliSettings(new CodexCliSettingsDbo(command, seconds));
    } catch (final IllegalArgumentException e) {
      return page.render(session, model, HttpStatus.BAD_REQUEST, HARNESSES)
          .addObject("codexField", "codexRunTimeoutSeconds")
          .addObject("codexSettingsError", e instanceof NumberFormatException
              ? "Enter a whole number of seconds." : e.getMessage())
          .addObject("codexExecutable", executable)
          .addObject("codexRunTimeoutSeconds", timeout);
    } catch (final IOException e) {
      log.error("Could not save Codex settings", e);
      return page.render(session, model, HttpStatus.INTERNAL_SERVER_ERROR, HARNESSES)
          .addObject("codexSettingsError", "Could not save Codex settings.")
          .addObject("codexExecutable", executable);
    }
    redirect.addFlashAttribute("codexSettingsSaved", true);
    return new ModelAndView("redirect:/settings#harnesses");
  }
}
