package org.tubalabs.canai.app.settings.appearance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationEventPublisher;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.tools.RepositoryYaml;

class BoardAppearanceServiceTest {
  private final BoardBaseService boards = mock(BoardBaseService.class);
  private final BoardBaseDbo board = new BoardBaseDbo("atlas", "Atlas", "git", null);

  @Test
  void legacyBackgroundDefaultsToHomeBaseAndKeepsTheImage(@TempDir Path root) throws Exception {
    when(boards.sourceCheckoutDirectory(board)).thenReturn(root.resolve("checkout"));
    final Path file = root.resolve("appearance.yml");
    assertThat(service().load(board)).isEqualTo(BoardAppearanceDbo.DEFAULT);
    Files.writeString(file, "background: '#aa22ff'\niconBase64: 'YWJj'\n");
    assertThat(service().load(board))
        .isEqualTo(new BoardAppearanceDbo(BoardTheme.HOME_BASE, "YWJj", false));
    service().save(board, BoardTheme.FIREFLY, true, false, InputStream.nullInputStream());
    assertThat(Files.readString(file)).doesNotContain("background");
    assertThat(service().load(board))
        .isEqualTo(new BoardAppearanceDbo(BoardTheme.FIREFLY, "YWJj", true));
  }

  private BoardAppearanceService service() {
    final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());
    return new BoardAppearanceService(boards, yaml, mock(ApplicationEventPublisher.class));
  }
}
