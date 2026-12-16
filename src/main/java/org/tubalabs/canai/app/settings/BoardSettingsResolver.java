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
  static final int DEFAULT_PARALLELISM = 1;
  static final int DEFAULT_RECOVERY_TIMEOUT_SECONDS = 300;
  static final int DEFAULT_HOOK_TIMEOUT_SECONDS = 30;

  private final BoardEngineSettings engines;

  BoardSettingsDbo appDefaults(BoardSettingsDbo settings) {
    return engines.completeDefaults(withDefaultParallelism(settings));
  }

  static BoardSettingsDbo scheduling(BoardSettingsDbo settings) {
    final BoardSettingsDbo defaults = withDefaultParallelism(settings);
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
    engines.validate(settings, requireHarness);
  }

  private static void validateScheduling(BoardSettingsDbo settings) {
    final int parallelism = settings.maxParallelism().orElse(DEFAULT_PARALLELISM);
    if (parallelism < MIN_PARALLELISM || parallelism > MAX_PARALLELISM) {
      throw new IllegalArgumentException(
          "Max parallelism must be between " + MIN_PARALLELISM + " and " + MAX_PARALLELISM + ".");
    }
    settings.recoveryTimeoutSeconds().ifPresent(value -> requirePositive(value, "Recovery timeout"));
    settings.hookTimeoutSeconds().ifPresent(value -> requirePositive(value, "Hook timeout"));
  }

  private static void requirePositive(int seconds, String label) {
    if (seconds < 1) {
      throw new IllegalArgumentException(label + " must be at least one second.");
    }
  }

  static BoardSettingsDbo boardFields(BoardSettingsDbo settings) {
    return settings.toBuilder().maxParallelism(Optional.empty()).hookTimeoutSeconds(Optional.empty())
        .build();
  }

  static BoardSettingsDbo withDefaultParallelism(BoardSettingsDbo settings) {
    return settings.maxParallelism().isPresent() ? settings
        : settings.toBuilder().maxParallelism(Optional.of(DEFAULT_PARALLELISM)).build();
  }

  static BoardSettingsDbo overlay(BoardSettingsDbo defaults, BoardSettingsDbo overrides) {
    return defaults.toBuilder()
        .recoveryTimeoutSeconds(
            overrides.recoveryTimeoutSeconds().or(defaults::recoveryTimeoutSeconds))
        .suggestedDesignEngine(BoardEngineSettings.overlay(defaults.suggestedDesignEngine(),
            overrides.suggestedDesignEngine()))
        .suggestedImplementationEngine(BoardEngineSettings.overlay(
            defaults.suggestedImplementationEngine(), overrides.suggestedImplementationEngine()))
        .suggestedMergeEngine(BoardEngineSettings.overlay(defaults.suggestedMergeEngine(),
            overrides.suggestedMergeEngine()))
        .suggestedWithdrawTicketEngine(BoardEngineSettings.overlay(
            defaults.suggestedWithdrawTicketEngine(), overrides.suggestedWithdrawTicketEngine()))
        .testingBranch(overrides.testingBranch())
        .deploymentBranch(overrides.deploymentBranch())
        .runningPlacement(overrides.runningPlacement())
        .markReadyByDefault(overrides.markReadyByDefault())
        .skipDesignByDefault(overrides.skipDesignByDefault())
        .build();
  }
}
