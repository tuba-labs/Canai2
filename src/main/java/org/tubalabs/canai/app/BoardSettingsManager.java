package org.tubalabs.canai.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.tools.CanaiDirectory;

@Service
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class BoardSettingsManager {
  public static final int MIN_PARALLELISM = 1;
  public static final int MAX_PARALLELISM = 10;
  public static final int DEFAULT_PARALLELISM = 1;
  public static final int DEFAULT_RECOVERY_TIMEOUT_SECONDS = 300;
  public static final int DEFAULT_HOOK_TIMEOUT_SECONDS = 30;

  private static final String SETTINGS = "board-settings.yml";
  private static final BoardSettingsDbo EMPTY = BoardSettingsDbo.builder().build();

  private final CanaiRuntimeDirectory runtimeDirectory;
  private final BoardBaseStore boards;
  private final YamlSettingsStore store;
  private final BoardEngineSettings engines;

  public Optional<BoardSettingsDbo> loadAppSettings() throws IOException {
    return store.load(runtimeDirectory.path().resolve(SETTINGS), BoardSettingsDbo.class);
  }

  public BoardSettingsDbo loadAppDefaults() throws IOException {
    return engines.completeDefaults(withDefaultParallelism(loadAppSettings().orElse(EMPTY)));
  }

  public void saveAppSettings(BoardSettingsDbo settings) throws IOException {
    final BoardSettingsDbo defaults = withDefaultParallelism(settings);
    validate(defaults, true);
    store.save(runtimeDirectory.path().resolve(SETTINGS), defaults);
  }

  /** Returns the saved settings for this board, including only its own overrides. */
  public Optional<BoardSettingsDbo> loadActualSettings(BoardBaseDbo board) throws IOException {
    return store.load(boardSettingsFile(board), BoardSettingsDbo.class)
        .map(BoardSettingsManager::boardFields);
  }

  public void saveBoardSettings(BoardBaseDbo board, BoardSettingsDbo settings) throws IOException {
    final BoardSettingsDbo overrides = boardFields(settings);
    validate(overrides, false);
    store.save(boardSettingsFile(board), overrides);
  }

  BoardSettingsDbo loadScheduling() throws IOException {
    final BoardSettingsDbo settings = withDefaultParallelism(loadAppSettings().orElse(EMPTY));
    validateScheduling(settings);
    return settings;
  }

  Duration recoveryTimeout(BoardBaseDbo board, BoardSettingsDbo appSettings) throws IOException {
    final int seconds = loadActualSettings(board).flatMap(BoardSettingsDbo::recoveryTimeoutSeconds)
        .or(() -> appSettings.recoveryTimeoutSeconds()).orElse(DEFAULT_RECOVERY_TIMEOUT_SECONDS);
    requirePositive(seconds, "Recovery timeout");
    return Duration.ofSeconds(seconds);
  }

  Duration hookTimeout() throws IOException {
    return Duration.ofSeconds(loadScheduling().hookTimeoutSeconds()
        .orElse(DEFAULT_HOOK_TIMEOUT_SECONDS));
  }

  public BoardBranches loadBranches(BoardBaseDbo board) throws IOException {
    return loadActualSettings(board).map(BoardSettingsDbo::branches).orElseGet(BoardBranches::unset);
  }

  /** Applies board overrides and resolves the harness used for each stage. */
  public BoardSettingsDbo loadEffectiveSettings(BoardBaseDbo board) throws IOException {
    final BoardSettingsDbo effective = loadTicketDefaults(board);
    try {
      validate(effective, true);
    } catch (final IllegalArgumentException e) {
      throw new IllegalStateException(e.getMessage(), e);
    }
    return effective;
  }

  /** Resolves board and app preferences even when some stages still need configuration. */
  public BoardSettingsDbo loadTicketDefaults(BoardBaseDbo board) throws IOException {
    final BoardSettingsDbo defaults = loadAppDefaults();
    return overlay(defaults, loadActualSettings(board).orElse(EMPTY));
  }

  private void validate(BoardSettingsDbo settings, boolean requireHarness) {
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

  private static BoardSettingsDbo boardFields(BoardSettingsDbo settings) {
    return settings.toBuilder().maxParallelism(Optional.empty()).hookTimeoutSeconds(Optional.empty())
        .build();
  }

  private static BoardSettingsDbo withDefaultParallelism(BoardSettingsDbo settings) {
    return settings.maxParallelism().isPresent() ? settings
        : settings.toBuilder().maxParallelism(Optional.of(DEFAULT_PARALLELISM)).build();
  }

  private Path boardSettingsFile(BoardBaseDbo board) throws IOException {
    final Path checkout = boards.checkoutDirectory(board);
    final Path settingsDirectory = checkout.resolve(CanaiDirectory.NAME);
    if (!Files.isDirectory(checkout, LinkOption.NOFOLLOW_LINKS)
        || Files.isSymbolicLink(checkout.getParent())
        || Files.isSymbolicLink(settingsDirectory)) {
      throw new IOException("Board settings require a local checkout at " + checkout);
    }
    return settingsDirectory.resolve(SETTINGS);
  }

  private static BoardSettingsDbo overlay(BoardSettingsDbo defaults, BoardSettingsDbo overrides) {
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
        .build();
  }
}
