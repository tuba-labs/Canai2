package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.deployment.AgentUpgrade;
import org.tubalabs.canai.app.deployment.DeploymentLauncher;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiLogs;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.submission.AppPromptWarnings;
import org.tubalabs.canai.board.CacheLifetimesDbo;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.codex.CodexCliSettingsDbo;
import org.tubalabs.canai.integration.ai.codex.CodexCliSettingsService;
import org.tubalabs.canai.integration.path.PathToolManager;

@Component
@RequiredArgsConstructor
@Slf4j
class AppSettingsPage {
  private final CanaiRuntimeDirectory runtimeDirectory;
  private final AppPromptWarnings appWarnings;
  private final RestartAdmission admission;
  private final CanaiLogs logs;
  private final PathToolManager pathTools;
  private final BoardSettingsManager settings;
  private final DeploymentLauncher deployment;
  private final AgentUpgrade upgrade;
  private final HarnessRegistry harnesses;
  private final CodexCliSettingsService codexSettings;
  private final ModelPricingService pricing;

  ModelAndView render(HttpSession session, Model model, HttpStatus status, String tab) {
    final Map<String, List<AIModel>> models = harnesses.modelsByHarness();
    final ModelAndView page = new ModelAndView("settings", status)
        .addObject("activeSettingsTab", tab)
        .addObject("settingsToken", FormToken.forSession(session))
        .addObject("workSettings", admission.workSettings())
        .addObject("agent", upgrade.status())
        .addObject("deploymentBoard", deployment.board().orElse(null))
        .addObject("runtimeDirectory", runtimeDirectory.path())
        .addObject("consoleLogDirectory", logs.consoleDirectory().orElse(null))
        .addObject("applicationLogFile", logs.logFile().orElse(null))
        .addObject("harnessRunDirectory", runtimeDirectory.runs())
        .addObject("harnesses", harnesses.all())
        .addObject("modelsByHarness", models);
    if (!model.containsAttribute("settingsForm")) {
      loadBoardDefaults(page);
    }
    page.addObject("cacheDefaults", CacheLifetimesDbo.DEFAULTS);
    if (!model.containsAttribute("cacheForm")) {
      try {
        page.addObject("cacheForm", settings.loadCacheLifetimes());
      } catch (final IOException e) {
        log.error("Could not load cache intervals", e);
        page.addObject("cacheError", "Could not load cache intervals.");
      }
    }
    loadCodexSettings(page);
    loadPricing(page, models);
    try {
      page.addObject("appBytes", appWarnings.threshold());
      page.addObject("appWarnings", appWarnings.list());
    } catch (final IOException unavailable) {
      page.addObject("appBytesError", "App prompt measurements unavailable.");
    }
    addTools(page);
    return page;
  }

  private void loadPricing(ModelAndView page, Map<String, List<AIModel>> models) {
    final List<PriceOption> options = new ArrayList<>();
    try {
      for (final Harness harness : harnesses.all()) {
        for (final AIModel model : models.get(harness.id())) {
          options.add(option(harness.id(), model.modelName()));
        }
        options.add(option(harness.id(), ""));
      }
      page.addObject("pricingOptions", options);
    } catch (final IOException e) {
      log.error("Could not load model pricing", e);
      page.addObject("pricingError", "Could not load model pricing.");
    }
  }

  private PriceOption option(String harness, String model) throws IOException {
    final Optional<TokenCost> cost = pricing.cost(harness, model);
    return new PriceOption(harness, model,
        rate(cost.map(TokenCost::costPerInputToken)),
        rate(cost.map(TokenCost::costPerCachedToken)),
        rate(cost.map(TokenCost::costPerOutputToken)));
  }

  private static String rate(Optional<BigDecimal> cost) {
    return cost.map(value -> value.movePointRight(6).stripTrailingZeros().toPlainString())
        .orElse("");
  }

  private record PriceOption(String harness, String model, String input, String cached,
                             String output) {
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
