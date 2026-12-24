package org.tubalabs.canai.app.settings.appearance;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BoardLayoutChanged;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.BoardSettingsManager.Section;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.RunningPlacement;

@Service
@RequiredArgsConstructor
@Slf4j
public class BoardAppearanceService {
  private final BoardSettingsManager settings;
  private final ApplicationEventPublisher events;

  public BoardAppearanceDbo display(BoardBaseDbo board) {
    try {
      return load(board);
    } catch (final IOException e) {
      log.warn("Could not load appearance for {}", board.id(), e);
      return BoardAppearanceDbo.DEFAULT;
    }
  }

  public BoardAppearanceDbo load(BoardBaseDbo board) throws IOException {
    return settings.configuration(board).appearance();
  }

  public void save(BoardBaseDbo board, BoardTheme theme, boolean autoHideNeedsInput,
      boolean removeImage, InputStream image) throws IOException {
    save(board, theme, autoHideNeedsInput, removeImage, image, Optional.empty());
  }

  public void save(BoardBaseDbo board, BoardTheme theme, boolean autoHideNeedsInput,
      boolean removeImage, InputStream image, Optional<BoardSettingsDbo> layout)
      throws IOException {
    final byte[] upload = image.readNBytes(TabImage.MAX_BYTES + 1);
    final Optional<String> icon = upload.length > 0 ? Optional.of(TabImage.encode(upload))
        : removeImage ? Optional.of("") : Optional.empty();
    synchronized (settings.branchLock(board)) {
      final BoardAppearanceDbo previous = load(board);
      final BoardAppearanceDbo next = previous.toBuilder().theme(theme)
          .autoHideNeedsInput(autoHideNeedsInput).iconBase64(icon.orElse(previous.iconBase64()))
          .build();
      if (layout.isEmpty() || !layoutChanged(settings.boardOverrides(board), layout.get())) {
        settings.configuration(board).saveAppearance(next);
        events.publishEvent(new BoardLayoutChanged(board));
        return;
      }
      settings.saveBoardSettings(board, layout.get(), Section.LAYOUT, Optional.of(next));
    }
  }

  private static boolean layoutChanged(BoardSettingsDbo current, BoardSettingsDbo submitted) {
    return current.runningPlacement().orElse(RunningPlacement.SWIMLANE)
        != submitted.runningPlacement().orElseThrow()
        || !current.showWhip().equals(submitted.showWhip());
  }
}
