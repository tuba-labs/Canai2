package org.tubalabs.canai.app.settings.appearance;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardLayoutChanged;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.BoardSettingsManager.Section;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.RunningPlacement;

@Service
@RequiredArgsConstructor
@Slf4j
public class BoardAppearanceService {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final YamlSettingsStore yaml;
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
    return yaml.load(file(board), BoardAppearanceDbo.class).orElse(BoardAppearanceDbo.DEFAULT);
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
        yaml.save(file(board), next);
        events.publishEvent(new BoardLayoutChanged(board));
        return;
      }
      saveWithLayout(board, previous, next, layout.get());
    }
  }

  private void saveWithLayout(BoardBaseDbo board, BoardAppearanceDbo previous,
      BoardAppearanceDbo next, BoardSettingsDbo layout) throws IOException {
    final Path path = file(board);
    yaml.save(path, next);
    try {
      // The layout save publishes BoardLayoutChanged once both settings are in place.
      settings.saveBoardSettings(board, layout, Section.LAYOUT);
    } catch (final IOException | IllegalArgumentException e) {
      try {
        yaml.save(path, previous);
      } catch (final IOException rollback) {
        rollback.addSuppressed(e);
        throw rollback;
      }
      throw e;
    }
  }

  private static boolean layoutChanged(BoardSettingsDbo current, BoardSettingsDbo submitted) {
    return current.runningPlacement().orElse(RunningPlacement.SWIMLANE)
        != submitted.runningPlacement().orElseThrow()
        || !current.showWhip().equals(submitted.showWhip());
  }

  private Path file(BoardBaseDbo board) throws IOException {
    return boards.sourceCheckoutDirectory(board).resolveSibling("appearance.yml");
  }
}
