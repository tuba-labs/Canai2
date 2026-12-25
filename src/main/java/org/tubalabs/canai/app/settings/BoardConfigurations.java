package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.board.configuration.ConfigurationFiles;
import org.tubalabs.canai.board.configuration.ConfigurationReceiptDbo;
import org.tubalabs.canai.board.configuration.RetiredPrompts;

/** One configuration lock per data checkout, shared by all editors and synchronization. */
@Service
@RequiredArgsConstructor
public final class BoardConfigurations {
  private final BoardBaseService boards;
  private final ConfigurationCodec codec;
  private final Map<Path, BoardConfiguration> opened = new HashMap<>();

  @EventListener(OwnershipAcquired.class)
  synchronized void clear() {
    opened.clear();
  }

  public BoardConfiguration forBoard(BoardBaseDbo board) throws IOException {
    final Path data = boards.boardCheckoutDirectory(board);
    synchronized (this) {
      final BoardConfiguration previous = opened.get(data);
      if (previous != null && previous.board().gitPath().equals(board.gitPath())) {
        return previous;
      }
      final ConfigurationFiles files = new ConfigurationFiles(data);
      final Optional<ConfigurationReceiptDbo> receipt = RetiredPrompts.migrate(files,
          boards.sourceCheckoutDirectory(board));
      final ConfigurationReceiptDbo saved = receipt.isPresent() ? receipt.get()
          : migrate(board, files);
      final BoardConfiguration result = new BoardConfiguration(board, files, saved, codec);
      opened.put(data, result);
      return result;
    }
  }

  private ConfigurationReceiptDbo migrate(BoardBaseDbo board, ConfigurationFiles files)
      throws IOException {
    final ConfigurationFiles source = new ConfigurationFiles(boards.sourceCheckoutDirectory(board));
    final Map<String, String> legacy = source.read(true);
    try {
      codec.upgrade(legacy);
      codec.validate(board, legacy);
    } catch (final IllegalArgumentException e) {
      throw new IOException("Check legacy board configuration before importing.", e);
    }
    final ConfigurationReceiptDbo saved =
        new ConfigurationReceiptDbo(legacy, !legacy.isEmpty(), "");
    // Preserve the usable legacy generation even if a previous import stopped midway.
    files.remember(saved);
    if (!legacy.isEmpty() && files.read(false).isEmpty()) {
      files.install(Map.of(), saved);
    }
    return saved;
  }
}
