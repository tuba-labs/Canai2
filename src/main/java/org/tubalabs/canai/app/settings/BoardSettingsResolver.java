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
  static final int MAX_PARALLELISM = 10;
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

  Duration recoveryTimeout(Optional<BoardSettingsDbo> overrides, BoardSettingsDbo appSettings) {
    final int seconds = overrides.flatMap(BoardSettingsDbo::recoveryTimeoutSeconds)
        .or(() -> appSettings.recoveryTimeoutSeconds()).orElse(DEFAULT_RECOVERY_TIMEOUT_SECONDS);
    requirePositive(seconds, "Recovery timeout");
    return Duration.ofSeconds(seconds);
  }

  void validate(BoardSettingsDbo settings, boolean requireHarness) {
    validateScheduling(settings);
    settings.branches();
    if (settings.publishBlog()) {
      validateBlogBranches(settings, "gh-pages");
    }
    engines.validate(settings, requireHarness);
  }

  static void validateBlogBranches(BoardSettingsDbo settings, String branch) {
    if (settings.testingBranch().filter(branch::equalsIgnoreCase).isPresent()
        || settings.deploymentBranch().filter(branch::equalsIgnoreCase).isPresent()) {
      throw new IllegalArgumentException("Reserve " + branch + " for the development blog. "
          + "Choose other testing and deployment branches in Board settings.");
    }
  }

  private static void validateScheduling(BoardSettingsDbo settings) {
    settings.writeParallelism().ifPresent(value -> requireParallelism(value, "Write parallelism"));
    settings.readOnlyParallelism().ifPresent(value ->
        requireParallelism(value, "Read-only parallelism"));
    settings.maxResourceLeases().ifPresent(value ->
        requireParallelism(value, "Maximum resource leases"));
    settings.recoveryTimeoutSeconds().ifPresent(value -> requirePositive(value, "Recovery timeout"));
    settings.hookTimeoutSeconds().ifPresent(value -> requirePositive(value, "Hook timeout"));
  }

  private static void requireParallelism(int value, String label) {
    if (value < MIN_PARALLELISM || value > MAX_PARALLELISM) {
      throw new IllegalArgumentException(
          label + " must be between " + MIN_PARALLELISM + " and " + MAX_PARALLELISM + ".");
    }
  }

  private static void requirePositive(int seconds, String label) {
    if (seconds < 1) {
      throw new IllegalArgumentException(label + " must be at least one second.");
    }
  }

  static BoardSettingsDbo boardFields(BoardSettingsDbo settings) {
    return settings.toBuilder().writeParallelism(Optional.empty())
        .readOnlyParallelism(Optional.empty()).maxResourceLeases(Optional.empty())
        .hookTimeoutSeconds(Optional.empty())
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
        .recoveryTimeoutSeconds(
            overrides.recoveryTimeoutSeconds().or(defaults::recoveryTimeoutSeconds))
        .suggestedClassificationEngine(BoardEngineSettings.overlay(
            defaults.suggestedClassificationEngine(), overrides.suggestedClassificationEngine()))
        .suggestedDesignEngine(BoardEngineSettings.overlay(defaults.suggestedDesignEngine(),
            overrides.suggestedDesignEngine()))
        .suggestedImplementationEngine(BoardEngineSettings.overlay(
            defaults.suggestedImplementationEngine(), overrides.suggestedImplementationEngine()))
        .suggestedInvestigationEngine(BoardEngineSettings.overlay(
            defaults.suggestedInvestigationEngine(), overrides.suggestedInvestigationEngine()))
        .suggestedMergeEngine(BoardEngineSettings.overlay(defaults.suggestedMergeEngine(),
            overrides.suggestedMergeEngine()))
        .suggestedWithdrawTicketEngine(BoardEngineSettings.overlay(
            defaults.suggestedWithdrawTicketEngine(), overrides.suggestedWithdrawTicketEngine()))
        .testingBranch(overrides.testingBranch())
        .deploymentBranch(overrides.deploymentBranch())
        .runningPlacement(overrides.runningPlacement())
        .restartBehaviour(overrides.restartBehaviour())
        .markReadyByDefault(overrides.markReadyByDefault())
        .skipDesignByDefault(overrides.skipDesignByDefault())
        .aiTestsByDefault(overrides.aiTestsByDefault())
        .publishBlog(overrides.publishBlog())
        .includeBlogDetails(overrides.includeBlogDetails())
        .build();
  }
}
