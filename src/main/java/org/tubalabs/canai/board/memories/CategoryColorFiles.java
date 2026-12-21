package org.tubalabs.canai.board.memories;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.tubalabs.canai.board.CardColor;
import org.tubalabs.canai.tools.RepositoryFiles;

record CategoryColorFiles(RepositoryFiles files, Path directory) {
  private static final ObjectMapper JSON = new ObjectMapper();

  Map<String, CardColor> load() throws IOException {
    final Map<String, CardColor> colors = new HashMap<>();
    for (final Path file : files.entries(directory)) {
      if (file.getFileName().toString().endsWith(".color")) {
        final CategoryColorDbo entry = JSON.readValue(files.text(file), CategoryColorDbo.class);
        final String key = MemoryCategoryName.key(entry.category());
        if (!file.equals(path(key)) || colors.put(key, entry.color()) != null) {
          throw new IOException("Inconsistent category color.");
        }
      }
    }
    return Map.copyOf(colors);
  }

  void save(CategoryColorDbo entry) throws IOException {
    files.writeText(path(MemoryCategoryName.key(entry.category())), JSON.writeValueAsString(entry));
  }

  void clear(String key) throws IOException {
    final Path file = path(key);
    if (files.regular(file)) {
      Files.delete(file);
    }
  }

  private Path path(String key) {
    return directory.resolve(UUID.nameUUIDFromBytes(key.getBytes(UTF_8)) + ".color");
  }
}
