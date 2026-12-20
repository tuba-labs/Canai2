package org.tubalabs.canai.app.notification.settings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.tools.RepositoryFiles;

@Repository
@RequiredArgsConstructor
final class BotConnectionRepository {
  private final CanaiRuntimeDirectory runtime;
  private final YamlSettingsStore yaml;

  private Path directory(String board) {
    if (!board.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")) {
      throw new IllegalArgumentException("Choose a bot connection on this board.");
    }
    return runtime.path().resolve("notifications/bots").resolve(board);
  }

  Map<UUID, BotConnectionDbo> load(String board) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(runtime.path());
    final Path directory = directory(board);
    final Map<UUID, BotConnectionDbo> bots = new LinkedHashMap<>();
    for (final Path file : files.entries(directory)) {
      if (file.getFileName().toString().endsWith(".yml")) {
        files.requireFile(file);
        final BotConnectionDbo bot = yaml.load(file, BotConnectionDbo.class).orElseThrow();
        if (!board.equals(bot.board()) || !file.equals(directory.resolve(bot.id() + ".yml"))) {
          throw new IOException("Bot connection identity mismatch.");
        }
        bots.put(bot.id(), bot);
      }
    }
    return bots;
  }

  void save(BotConnectionDbo bot) throws IOException {
    final Path directory = directory(bot.board());
    new RepositoryFiles(runtime.path()).createDirectories(directory);
    yaml.save(directory.resolve(bot.id() + ".yml"), bot);
  }

  void remove(String board, UUID id) throws IOException {
    Files.delete(directory(board).resolve(id + ".yml"));
  }
}
