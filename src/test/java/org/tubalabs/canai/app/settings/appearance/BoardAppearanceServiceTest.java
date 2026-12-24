package org.tubalabs.canai.app.settings.appearance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
import org.tubalabs.canai.app.settings.BoardConfigurations;
import org.tubalabs.canai.app.settings.BoardSettingsFixture;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.BoardSettingsManager.Section;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.RunningPlacement;

class BoardAppearanceServiceTest {
  private final BoardBaseService boards = mock(BoardBaseService.class);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final BoardBaseDbo board = new BoardBaseDbo("atlas", "Atlas", "git", null);

  @Test
  void legacyBackgroundDefaultsToHomeBaseAndKeepsTheImage(@TempDir Path root) throws Exception {
    prepare(root);
    final Path file = root.resolve("appearance.yml");
    Files.writeString(file, "background: '#aa22ff'\niconBase64: 'YWJj'\n");
    assertThat(service().load(board))
        .isEqualTo(new BoardAppearanceDbo(BoardTheme.HOME_BASE, "YWJj", false, false));
    service().save(board, BoardTheme.FIREFLY, true, true, false, InputStream.nullInputStream(),
        Optional.empty());
    assertThat(Files.readString(file)).contains("background");
    assertThat(Files.readString(root.resolve("board/.canai/appearance.yml")))
        .contains("autoHideRunning: true").doesNotContain("background");
    assertThat(service().load(board))
        .isEqualTo(new BoardAppearanceDbo(BoardTheme.FIREFLY, "YWJj", true, true));
  }

  @Test
  void restoresAppearanceWhenLayoutWriteFails(@TempDir Path root) throws Exception {
    prepare(root);
    final BoardAppearanceService service = service();
    assertThat(service.load(board)).isEqualTo(BoardAppearanceDbo.DEFAULT);
    service.save(board, BoardTheme.HAPPY, true, false, false, InputStream.nullInputStream(),
        Optional.empty());
    final BoardAppearanceDbo original = service.load(board);
    final BoardSettingsDbo layout = BoardSettingsDbo.builder()
        .runningPlacement(Optional.of(RunningPlacement.LAST_COLUMN)).build();
    when(settings.boardOverrides(board)).thenReturn(BoardSettingsDbo.builder().build());
    doThrow(new IOException("Write failed")).when(settings)
        .saveBoardSettings(eq(board), eq(layout), eq(Section.LAYOUT), any());

    assertThatIOException().isThrownBy(() -> service.save(board, BoardTheme.FIREFLY, false,
        true, true, InputStream.nullInputStream(), Optional.of(layout)))
        .withMessage("Write failed");
    assertThat(service.load(board)).isEqualTo(original);
  }

  private void prepare(Path root) throws IOException {
    final Path source = Files.createDirectory(root.resolve("checkout"));
    when(boards.sourceCheckoutDirectory(board)).thenReturn(source);
    when(boards.checkoutDirectory(board)).thenReturn(source);
    when(boards.boardCheckoutDirectory(board))
        .thenReturn(Files.createDirectory(root.resolve("board")));
    final BoardConfigurations configs = BoardSettingsFixture.configurations(boards);
    when(settings.configuration(board)).thenAnswer(call -> configs.forBoard(board));
    when(settings.branchLock(board)).thenReturn(board);
  }

  private BoardAppearanceService service() {
    return new BoardAppearanceService(settings,
        mock(ApplicationEventPublisher.class));
  }
}
