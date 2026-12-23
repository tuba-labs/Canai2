package org.tubalabs.canai.board.memories;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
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
    // Older journals could be interrupted after writing the source alias.
    final Optional<CategoryMergeDbo> pending = pending();
    if (pending.isPresent()) {
      final CategoryMergeDbo plan = pending.orElseThrow();
      final String target = edges.remove(MemoryCategoryName.key(plan.retired().category()));
      if (target != null && !target.equals(plan.survivor().category())) {
        throw new IOException("Conflicting category alias during merge.");
      }
    }
    return CategoryAliases.resolve(edges);
  }

  Optional<CategoryMergeDbo> pending() throws IOException {
    return files.regular(journal())
        ? Optional.of(JSON.readValue(files.text(journal()), CategoryMergeDbo.class))
        : Optional.empty();
  }

  void prepare(CategoryMergeDbo approval) throws IOException {
    if (files.regular(journal())) {
      throw new IOException("Refresh the board to finish the previous category merge.");
    }
    files.writeText(journal(), JSON.writeValueAsString(approval));
  }

  void updateSurvivor(CategoryMergeDbo plan, String reference) throws IOException {
    if (plan.edit() != null) {
      final CategoryEditDbo edit = plan.edit();
      texts.edits().apply(new CategoryEditDbo(
          new CategoryInstructionsDbo(reference, edit.before().markdown()), edit.markdown(),
          edit.previousColor(), edit.color()));
    } else if (!plan.resolved().equals(plan.survivor().markdown())) {
      texts.save(new CategoryInstructionsDbo(reference, plan.resolved()));
    }
  }

  void complete() throws IOException {
    Files.delete(journal());
  }

  void bind(String key, String id) throws IOException {
    final Path path = path(key);
    final CategoryAliasDbo alias = JSON.readValue(files.text(path), CategoryAliasDbo.class);
    if (!alias.survivor().equals(id)) {
      files.writeText(path, JSON.writeValueAsString(new CategoryAliasDbo(alias.retired(), id)));
    }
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
