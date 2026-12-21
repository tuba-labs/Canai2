package org.tubalabs.canai.app.settings.appearance;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.YamlSettingsStore;

@Service
@RequiredArgsConstructor
public class BoardAppearanceService {
  private final BoardBaseService boards;
  private final YamlSettingsStore yaml;

  public BoardAppearanceDbo load(BoardBaseDbo board) throws IOException {
    return yaml.load(file(board), BoardAppearanceDbo.class).orElse(BoardAppearanceDbo.DEFAULT);
  }

  public synchronized void save(BoardBaseDbo board, String background, boolean removeImage,
      InputStream image) throws IOException {
    final byte[] upload = image.readNBytes(TabImage.MAX_BYTES + 1);
    final BoardAppearanceDbo.BoardAppearanceDboBuilder next = load(board).toBuilder()
        .background(background);
    if (upload.length > 0) {
      next.iconBase64(TabImage.encode(upload));
    } else if (removeImage) {
      next.iconBase64("");
    }
    yaml.save(file(board), next.build());
  }

  private Path file(BoardBaseDbo board) throws IOException {
    return boards.sourceCheckoutDirectory(board).resolveSibling("appearance.yml");
  }
}
