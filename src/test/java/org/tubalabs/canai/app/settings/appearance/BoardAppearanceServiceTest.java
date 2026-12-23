package org.tubalabs.canai.app.settings.appearance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationEventPublisher;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.BoardSettingsManager.Section;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.RunningPlacement;
import org.tubalabs.canai.tools.RepositoryYaml;

class BoardAppearanceServiceTest {
  private final BoardBaseService boards = mock(BoardBaseService.class);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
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

  @Test
  void restoresAppearanceWhenLayoutWriteFails(@TempDir Path root) throws Exception {
    when(boards.sourceCheckoutDirectory(board)).thenReturn(root.resolve("checkout"));
    final BoardAppearanceService service = service();
    service.save(board, BoardTheme.HAPPY, true, false, InputStream.nullInputStream());
    final BoardAppearanceDbo original = service.load(board);
    final BoardSettingsDbo layout = BoardSettingsDbo.builder()
        .runningPlacement(Optional.of(RunningPlacement.LAST_COLUMN)).build();
    when(settings.boardOverrides(board)).thenReturn(BoardSettingsDbo.builder().build());
    doThrow(new IOException("Write failed")).when(settings)
        .saveBoardSettings(board, layout, Section.LAYOUT);

    assertThatIOException().isThrownBy(() -> service.save(board, BoardTheme.FIREFLY, false,
        true, InputStream.nullInputStream(), Optional.of(layout))).withMessage("Write failed");
    assertThat(service.load(board)).isEqualTo(original);
  }

  private BoardAppearanceService service() {
    when(settings.branchLock(board)).thenReturn(board);
    final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());
    return new BoardAppearanceService(boards, settings, yaml,
        mock(ApplicationEventPublisher.class));
  }
}
