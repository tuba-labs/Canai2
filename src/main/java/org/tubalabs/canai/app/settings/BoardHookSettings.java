package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.deployment.DeploymentLauncher;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo.Hook;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo;
import org.tubalabs.canai.board.hooks.HookCommand;
import org.tubalabs.canai.board.hooks.TicketHook;

/** Executable configuration is local to the board registration. */
@Service
@RequiredArgsConstructor
public class BoardHookSettings {
  private final BoardBaseService boards;
  private final YamlSettingsStore store;
  private final DeploymentLauncher launcher;
  private final ApplicationEventPublisher events;

  public boolean replaced(BoardBaseDbo board, String command) {
    if (!launcher.manages(board)) {
      return false;
    }
    final HookCommand hook = new HookCommand(command);
    return hook.variables().isEmpty() && launcher.replaces(board, hook.process(Map.of()).command());
  }

  public BoardHookSettingsDbo load(BoardBaseDbo board) throws IOException {
    return store.load(file(board), BoardHookSettingsDbo.class)
        .orElseGet(() -> new BoardHookSettingsDbo(Map.of()));
  }

  public Optional<URI> testUrl(String board) {
    try {
      final Optional<BoardBaseDbo> registered = boards.find(board);
      if (registered.isPresent()) {
        return load(registered.get()).validTestUrl();
      }
    } catch (final IOException | RuntimeException unavailable) {
      // Keep the optional link out of messages when settings cannot be read.
      return Optional.empty();
    }
    return Optional.empty();
  }

  public Optional<Hook> buildVerifier(BoardBaseDbo board) throws IOException {
    return Optional.ofNullable(load(board).commands().get(TicketHook.VERIFY_REPAIR))
        .filter(hook -> hook.enabled() && !hook.command().isBlank());
  }

  public void save(BoardBaseDbo board, BoardHookSettingsDbo settings) throws IOException {
    if (!settings.testUrl().isEmpty() && settings.validTestUrl().isEmpty()) {
      throw new InvalidSetting("testUrl", "Enter an HTTP or HTTPS URL without credentials.");
    }
    settings.commands().forEach((hook, value) -> {
      if (value.enabled() || !value.command().isBlank()) {
        try {
          new HookCommand(value.command());
        } catch (final IllegalArgumentException e) {
          throw new InvalidSetting("command-" + hook.name(),
              hook.getLabel() + ". " + e.getMessage(), e);
        }
      }
    });
    if (!settings.hideDeployNow() && settings.deployment().manualOnlyNew()
        && settings.deployment().command().isBlank()) {
      throw new InvalidSetting("deploymentCommand",
          "Enter an application command to check for new merges before deploying manually.");
    }
    if (launchesCanai(settings.deployment())) {
      throw new InvalidSetting("deploymentCommand",
          "Use a project command. Manage Canai in App settings.");
    }
    store.save(file(board), settings);
    events.publishEvent(new BoardDeploymentChanged(board));
    events.publishEvent(new HookCoverageChanged(board));
  }

  public boolean launchesCanai(DeploymentSettingsDbo plan) {
    return !plan.command().isBlank()
        && launcher.launchesCanai(new HookCommand(plan.command()).process(Map.of()).command());
  }

  private Path file(BoardBaseDbo board) throws IOException {
    return boards.sourceCheckoutDirectory(board).resolveSibling("stage-hooks.yml");
  }
}
