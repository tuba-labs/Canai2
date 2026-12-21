package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.deployment.DeploymentLauncher;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.hooks.HookCommand;

/** Executable configuration is local to the board registration. */
@Service
@RequiredArgsConstructor
public class BoardHookSettings {
  private final BoardBaseService boards;
  private final YamlSettingsStore store;
  private final DeploymentLauncher launcher;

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

  public void save(BoardBaseDbo board, BoardHookSettingsDbo settings) throws IOException {
    settings.commands().forEach((hook, value) -> {
      if (value.enabled() || !value.command().isBlank()) {
        try {
          new HookCommand(value.command());
        } catch (final IllegalArgumentException e) {
          throw new IllegalArgumentException(hook.getLabel() + ". " + e.getMessage(), e);
        }
      }
    });
    store.save(file(board), settings);
  }

  private Path file(BoardBaseDbo board) throws IOException {
    return boards.checkoutDirectory(board).getParent().resolve("stage-hooks.yml");
  }
}
