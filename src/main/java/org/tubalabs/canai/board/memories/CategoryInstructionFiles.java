package org.tubalabs.canai.board.memories;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.tools.RepositoryFiles;

/** The first line identifies the category. The rest is the unmodified Markdown body. */
@RequiredArgsConstructor
final class CategoryInstructionFiles {
  private final RepositoryFiles files;
  private final Path directory;

  CategoryEditFiles edits() {
    return new CategoryEditFiles(files, directory, this);
  }

  CategoryMergeFiles merges() {
    return new CategoryMergeFiles(files, directory, this);
  }

  Map<String, CategoryInstructionsDbo> load() throws IOException {
    final Map<String, CategoryInstructionsDbo> saved = new HashMap<>();
    for (final Path file : files.entries(directory)) {
      if (!file.getFileName().toString().endsWith(".md")) {
        continue;
      }
      final String text = files.text(file);
      final int end = text.indexOf('\n');
      if (end < 1) {
        throw new IOException("Missing category name in " + file);
      }
      final String category = text.substring(0, end).replaceFirst("\\r$", "");
      final String key = MemoryCategoryName.key(category);
      if (!path(key).equals(file) || saved.containsKey(key)) {
        throw new IOException("Inconsistent category instructions in " + file);
      }
      try {
        saved.put(key, new CategoryInstructionsDbo(MemoryCategoryName.require(category),
            text.substring(end + 1)));
      } catch (final IllegalArgumentException e) {
        throw new IOException("Invalid category name in " + file, e);
      }
    }
    return saved;
  }

  void save(CategoryInstructionsDbo entry) throws IOException {
    final Path file = path(MemoryCategoryName.key(entry.category()));
    files.writeText(file, entry.category() + "\n" + entry.markdown());
  }

  void clear(String key) throws IOException {
    final Path file = path(key);
    if (files.regular(file)) {
      Files.delete(file);
    }
  }

  private Path path(String key) {
    return directory.resolve(UUID.nameUUIDFromBytes(key.getBytes(UTF_8)) + ".md");
  }
}
