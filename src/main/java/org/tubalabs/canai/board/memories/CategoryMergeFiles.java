package org.tubalabs.canai.board.memories;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Replay approved writes on open. Never replace unexpected instructions during recovery. */
record CategoryMergeFiles(RepositoryFiles files, Path directory, CategoryInstructionFiles texts) {
  private static final ObjectMapper JSON = new ObjectMapper();

  CategoryAliases load() throws IOException {
    texts.edits().recover();
    final Map<String, String> edges = new HashMap<>();
    for (final Path file : files.entries(directory)) {
      if (file.getFileName().toString().endsWith(".alias")) {
        final CategoryAliasDbo alias = JSON.readValue(files.text(file), CategoryAliasDbo.class);
        final String key = MemoryCategoryName.key(alias.retired());
        if (!file.equals(path(key)) || edges.put(key, alias.survivor()) != null) {
          throw new IOException("Inconsistent category alias.");
        }
      }
    }
    if (files.regular(journal())) {
      final CategoryMergeDbo plan = JSON.readValue(files.text(journal()), CategoryMergeDbo.class);
      finish(plan, edges);
    }
    return CategoryAliases.resolve(edges);
  }

  void prepare(CategoryMergeDbo approval) throws IOException {
    if (files.regular(journal())) {
      throw new IOException("Refresh the board to finish the previous category merge.");
    }
    files.writeText(journal(), JSON.writeValueAsString(approval));
  }

  private void finish(CategoryMergeDbo plan, Map<String, String> edges) throws IOException {
    final String source = MemoryCategoryName.key(plan.retired().category());
    final String target = MemoryCategoryName.key(plan.survivor().category());
    final String name = plan.survivor().category();
    final Map<String, CategoryInstructionsDbo> current = texts.load();
    final String before = current.getOrDefault(source, plan.retired()).markdown();
    final String after = current.getOrDefault(target, new CategoryInstructionsDbo(name, ""))
        .markdown();
    if (edges.containsKey(target) || !edges.getOrDefault(source, name).equals(name)
        || !before.equals(plan.retired().markdown())
        || !(after.equals(plan.survivor().markdown()) || after.equals(plan.resolved()))) {
      throw new IOException("Conflicting edits during category merge. Inspect the journal.");
    }
    if (plan.retiredColor() != null) {
      final CategoryColorFiles colors = new CategoryColorFiles(files, directory);
      final CardTint color = colors.load().get(source);
      if (color != null && !color.rgb().equals(plan.retiredColor())) {
        throw new IOException("Conflicting color during category merge. Inspect the journal.");
      }
      colors.clear(source);
    } else if (plan.edit() != null) {
      texts.edits().apply(plan.edit());
    } else if (!plan.resolved().isEmpty()) {
      texts.save(new CategoryInstructionsDbo(name, plan.resolved()));
    }
    files.writeText(path(source), JSON.writeValueAsString(
        new CategoryAliasDbo(plan.retired().category(), name)));
    edges.put(source, name);
    texts.clear(source);
    Files.delete(journal());
  }

  void clear(String key) throws IOException {
    final Path file = path(key);
    if (files.regular(file)) {
      Files.delete(file);
    }
  }

  private Path path(String key) {
    return directory.resolve(UUID.nameUUIDFromBytes(key.getBytes(UTF_8)) + ".alias");
  }

  private Path journal() {
    return directory.resolve("merge.json");
  }
}
