package org.tubalabs.canai.app.settings.appearance;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardLayoutChanged;
import org.tubalabs.canai.app.settings.YamlSettingsStore;

@Service
@RequiredArgsConstructor
@Slf4j
public class BoardAppearanceService {
  private final BoardBaseService boards;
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

  public synchronized void save(BoardBaseDbo board, BoardTheme theme, boolean autoHideNeedsInput,
      boolean removeImage, InputStream image) throws IOException {
    final byte[] upload = image.readNBytes(TabImage.MAX_BYTES + 1);
    final BoardAppearanceDbo.BoardAppearanceDboBuilder next = load(board).toBuilder()
        .theme(theme).autoHideNeedsInput(autoHideNeedsInput);
    if (upload.length > 0) {
      next.iconBase64(TabImage.encode(upload));
    } else if (removeImage) {
      next.iconBase64("");
    }
    yaml.save(file(board), next.build());
    events.publishEvent(new BoardLayoutChanged(board));
  }

  private Path file(BoardBaseDbo board) throws IOException {
    return boards.sourceCheckoutDirectory(board).resolveSibling("appearance.yml");
  }
}
