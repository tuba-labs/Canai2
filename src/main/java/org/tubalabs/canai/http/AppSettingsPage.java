package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.codex.CodexCliSettingsDbo;
import org.tubalabs.canai.integration.ai.codex.CodexCliSettingsService;
import org.tubalabs.canai.integration.path.PathToolManager;

@Component
@RequiredArgsConstructor
@Slf4j
class AppSettingsPage {
  private final CanaiRuntimeDirectory runtimeDirectory;
  private final PathToolManager pathTools;
  private final BoardSettingsManager settings;
  private final HarnessRegistry harnesses;
  private final CodexCliSettingsService codexSettings;

  ModelAndView render(HttpSession session, Model model, HttpStatus status, String tab) {
    final ModelAndView page = new ModelAndView("settings", status)
        .addObject("activeSettingsTab", tab)
        .addObject("settingsToken", FormToken.forSession(session))
        .addObject("runtimeDirectory", runtimeDirectory.path())
        .addObject("harnesses", harnesses.all())
        .addObject("modelsByHarness", harnesses.modelsByHarness());
    if (!model.containsAttribute("settingsForm")) {
      loadBoardDefaults(page);
    }
    loadCodexSettings(page);
    addTools(page);
    return page;
  }

  private void loadBoardDefaults(ModelAndView page) {
    try {
      page.addObject("settingsForm",
          BoardSettingsForm.from(Optional.of(settings.loadAppDefaults())));
    } catch (final IOException e) {
      log.error("Could not load app board defaults", e);
      if (page.getStatus() == HttpStatus.OK) {
        page.setStatus(HttpStatus.INTERNAL_SERVER_ERROR);
      }
      page.addObject("settingsError", "Could not load board defaults.");
      page.addObject("settingsReadFailed", true);
    }
  }

  private void loadCodexSettings(ModelAndView page) {
    try {
      final CodexCliSettingsDbo codex = codexSettings.loadCliSettings()
          .orElseGet(() -> new CodexCliSettingsDbo(null));
      page.addObject("codexExecutable", codex.codexExecutable());
      page.addObject("codexRunTimeoutSeconds", codex.runTimeoutSeconds());
    } catch (final IOException e) {
      log.error("Could not load Codex harness settings", e);
      page.addObject("codexSettingsError", "Could not load Codex settings.");
      page.addObject("codexReadFailed", true);
    }
  }

  private void addTools(ModelAndView page) {
    final List<ToolStatus> tools = pathTools.getSupportedTools().stream()
        .map(tool -> new ToolStatus(tool.name(), tool.isAvailable(), tool.isCritical()))
        .sorted(Comparator.comparing(ToolStatus::name))
        .toList();
    page.addObject("availableTools", tools.stream().filter(ToolStatus::available).toList());
    page.addObject("missingTools", tools.stream().filter(Predicate.not(ToolStatus::available))
        .toList());
  }

  private record ToolStatus(String name, boolean available, boolean required) {
  }
}
