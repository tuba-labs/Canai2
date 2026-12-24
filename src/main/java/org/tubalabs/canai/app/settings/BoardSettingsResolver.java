package org.tubalabs.canai.app.settings;

import java.time.Duration;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.board.BoardSettingsDbo;

@Component
@RequiredArgsConstructor
class BoardSettingsResolver {
  static final int MIN_PARALLELISM = 1;
  static final int MAX_PARALLELISM = 50;
  static final int MAX_RESOURCE_LEASES = 10;
  static final int DEFAULT_WRITE_PARALLELISM = 1;
  static final int DEFAULT_READ_ONLY_PARALLELISM = 5;
  static final int DEFAULT_MAX_RESOURCE_LEASES = 1;
  static final int DEFAULT_RECOVERY_TIMEOUT_SECONDS = 300;
  static final int DEFAULT_HOOK_TIMEOUT_SECONDS = 30;

  private final BoardEngineSettings engines;

  BoardSettingsDbo appDefaults(BoardSettingsDbo settings) {
    return engines.completeDefaults(withSchedulingDefaults(settings));
  }

  static BoardSettingsDbo scheduling(BoardSettingsDbo settings) {
    final BoardSettingsDbo defaults = withSchedulingDefaults(settings);
    validateScheduling(defaults);
    return defaults;
  }

  static Duration hookTimeout(BoardSettingsDbo scheduling) {
    return Duration.ofSeconds(scheduling.hookTimeoutSeconds().orElse(DEFAULT_HOOK_TIMEOUT_SECONDS));
  }

  static Duration recoveryTimeout(BoardSettingsDbo appSettings) {
    final int seconds = appSettings.recoveryTimeoutSeconds()
        .orElse(DEFAULT_RECOVERY_TIMEOUT_SECONDS);
    requirePositive(seconds, "Recovery timeout");
    return Duration.ofSeconds(seconds);
  }

  void validate(BoardSettingsDbo settings, boolean requireHarness) {
    validateScheduling(settings);
    settings.branches();
    engines.validate(settings, requireHarness);
  }

  static void validateBlogBranches(BoardSettingsDbo settings, String branch) {
    if (settings.testingBranch().filter(branch::equalsIgnoreCase).isPresent()) {
      throw new IllegalArgumentException("Reserve " + branch + " for the development blog. "
          + "Choose another testing branch in Board settings.");
    }
  }

  private static void validateScheduling(BoardSettingsDbo settings) {
    settings.writeParallelism().ifPresent(value ->
        requireLimit(value, "Write parallelism", MAX_PARALLELISM));
    settings.readOnlyParallelism().ifPresent(value ->
        requireLimit(value, "Read-only parallelism", MAX_PARALLELISM));
    settings.maxResourceLeases().ifPresent(value ->
        requireLimit(value, "Maximum resource leases", MAX_RESOURCE_LEASES));
    settings.recoveryTimeoutSeconds().ifPresent(value -> requirePositive(value, "Recovery timeout"));
    settings.hookTimeoutSeconds().ifPresent(value -> requirePositive(value, "Hook timeout"));
  }

  private static void requireLimit(int value, String label, int maximum) {
    if (value < MIN_PARALLELISM || value > maximum) {
      throw new IllegalArgumentException(
          label + " must be between " + MIN_PARALLELISM + " and " + maximum + ".");
    }
  }

  private static void requirePositive(int seconds, String label) {
    if (seconds < 1) {
      throw new IllegalArgumentException(label + " must be at least one second.");
    }
  }

  static BoardSettingsDbo boardFields(BoardSettingsDbo settings) {
    return settings.toBuilder().writeParallelism(Optional.empty())
        .automaticDeployment(false).deploymentMinutes(Optional.empty())
        .readOnlyParallelism(Optional.empty()).maxResourceLeases(Optional.empty())
        .recoveryTimeoutSeconds(Optional.empty()).hookTimeoutSeconds(Optional.empty())
        .build();
  }

  static BoardSettingsDbo withSchedulingDefaults(BoardSettingsDbo settings) {
    return settings.toBuilder()
        .writeParallelism(settings.writeParallelism()
            .or(() -> Optional.of(DEFAULT_WRITE_PARALLELISM)))
        .readOnlyParallelism(settings.readOnlyParallelism()
            .or(() -> Optional.of(DEFAULT_READ_ONLY_PARALLELISM)))
        .maxResourceLeases(settings.maxResourceLeases()
            .or(() -> Optional.of(DEFAULT_MAX_RESOURCE_LEASES)))
        .build();
  }

  static BoardSettingsDbo overlay(BoardSettingsDbo defaults, BoardSettingsDbo overrides) {
    return defaults.toBuilder()
        .cacheSeconds(overrides.cacheSeconds())
        .maxFactCharacters(overrides.maxFactCharacters())
        .suggestedClassificationEngine(BoardEngineSettings.overlay(
            defaults.suggestedClassificationEngine(), overrides.suggestedClassificationEngine()))
        .suggestedDesignEngine(BoardEngineSettings.overlay(defaults.suggestedDesignEngine(),
            overrides.suggestedDesignEngine()))
        .suggestedImplementationEngine(BoardEngineSettings.overlay(
            defaults.suggestedImplementationEngine(), overrides.suggestedImplementationEngine()))
        .suggestedInvestigationEngine(BoardEngineSettings.overlay(
            defaults.suggestedInvestigationEngine(), overrides.suggestedInvestigationEngine()))
        .suggestedInvestigationInterviewEngine(overrides.suggestedInvestigationInterviewEngine()
            .or(defaults::suggestedInvestigationInterviewEngine))
        .suggestedMergeEngine(BoardEngineSettings.overlay(defaults.suggestedMergeEngine(),
            overrides.suggestedMergeEngine()))
        .suggestedWithdrawTicketEngine(BoardEngineSettings.overlay(
            defaults.suggestedWithdrawTicketEngine(), overrides.suggestedWithdrawTicketEngine()))
        .testingBranch(overrides.testingBranch())
        .workspacePoolSize(overrides.workspacePoolSize())
        .runningPlacement(overrides.runningPlacement())
        .knowledgeDisabled(overrides.knowledgeDisabled())
        .showWhip(overrides.showWhip())
        .markReadyByDefault(overrides.markReadyByDefault())
        .skipDesignByDefault(overrides.skipDesignByDefault())
        .aiTestsByDefault(overrides.aiTestsByDefault())
        .aiOnlyTesting(overrides.aiOnlyTesting())
        .editTicketDrafts(overrides.editTicketDrafts())
        .quickRegister(overrides.quickRegister())
        .publishBlog(overrides.publishBlog())
        .includeBlogDetails(overrides.includeBlogDetails())
        .build();
  }
}
