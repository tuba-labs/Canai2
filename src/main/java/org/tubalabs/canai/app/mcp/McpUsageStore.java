package org.tubalabs.canai.app.mcp;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.YamlSettingsStore;

@Component
@RequiredArgsConstructor
final class McpUsageStore {
  static final int DAYS = 30;
  private final CanaiRuntimeDirectory runtime;
  private final YamlSettingsStore yaml;

  Instant start(Instant now) throws IOException {
    final Path file = root().resolve("tracking.yml");
    final Optional<TrackingDbo> saved = yaml.load(file, TrackingDbo.class);
    if (saved.isPresent()) {
      return Instant.ofEpochMilli(saved.orElseThrow().started());
    }
    yaml.save(file, new TrackingDbo(now.toEpochMilli()));
    return Instant.ofEpochMilli(now.toEpochMilli());
  }

  List<McpUsageDayDbo> load(McpToolId tool) throws IOException {
    final Path directory = directory(tool);
    if (Files.notExists(directory, LinkOption.NOFOLLOW_LINKS)) {
      return List.of();
    }
    final List<McpUsageDayDbo> records = new ArrayList<>();
    try (final Stream<Path> files = Files.list(directory)) {
      for (final Path file : files.filter(path -> path.toString().endsWith(".yml")).toList()) {
        final McpUsageDayDbo day = yaml.load(file, McpUsageDayDbo.class).orElseThrow();
        if (!tool.equals(day.tool()) || !file.equals(file(day))) {
          throw new IOException("Unexpected MCP usage key.");
        }
        records.add(day);
      }
    }
    return records;
  }

  void save(McpUsageDayDbo day) throws IOException {
    yaml.save(file(day), day);
  }

  private Path file(McpUsageDayDbo day) throws IOException {
    return directory(day.tool()).resolve(Math.floorMod(day.day(), DAYS) + ".yml");
  }

  private Path directory(McpToolId tool) throws IOException {
    final String key = tool.board() + "\0" + tool.name();
    return checked(root().resolve(UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8))
        .toString()));
  }

  private Path root() throws IOException {
    return checked(runtime.path().resolve("mcp-usage"));
  }

  private Path checked(Path directory) throws IOException {
    if (Files.isSymbolicLink(directory)) {
      throw new IOException("Cannot use a linked MCP usage directory.");
    }
    return directory;
  }

  private record TrackingDbo(long started) {
  }
}
