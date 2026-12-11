package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.tools.CanaiDirectory;

@Component
@RequiredArgsConstructor
class BoardSettingsStore {
  private static final String SETTINGS = "board-settings.yml";

  private final CanaiRuntimeDirectory runtimeDirectory;
  private final BoardBaseService boards;
  private final YamlSettingsStore yaml;

  Optional<BoardSettingsDbo> loadApp() throws IOException {
    return yaml.load(runtimeDirectory.path().resolve(SETTINGS), BoardSettingsDbo.class);
  }

  void saveApp(BoardSettingsDbo settings) throws IOException {
    yaml.save(runtimeDirectory.path().resolve(SETTINGS), settings);
  }

  Optional<BoardSettingsDbo> loadBoard(BoardBaseDbo board) throws IOException {
    return yaml.load(boardSettingsFile(board), BoardSettingsDbo.class);
  }

  void saveBoard(BoardBaseDbo board, BoardSettingsDbo settings) throws IOException {
    yaml.save(boardSettingsFile(board), settings);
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
}
