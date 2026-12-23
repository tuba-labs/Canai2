package org.tubalabs.canai.board.memories;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Replay both fields from one approved edit, including after an interrupted merge. */
record CategoryEditFiles(RepositoryFiles files, Path directory, CategoryInstructionFiles texts) {
  private static final ObjectMapper JSON = new ObjectMapper();

  void prepare(CategoryEditDbo edit) throws IOException {
    if (files.regular(journal())) {
      throw new IOException("Refresh the board to finish the previous category edit.");
    }
    files.writeText(journal(), JSON.writeValueAsString(edit));
  }

  void recover() throws IOException {
    if (files.regular(journal())) {
      apply(JSON.readValue(files.text(journal()), CategoryEditDbo.class));
      Files.delete(journal());
    }
  }

  void apply(CategoryEditDbo edit) throws IOException {
    final String name = edit.before().category();
    final String key = MemoryCategoryName.key(name);
    final CategoryColorFiles colors = new CategoryColorFiles(files, directory);
    final String rgb = Optional.ofNullable(colors.load().get(key)).map(CardTint::rgb).orElse("");
    final String body = texts.load().getOrDefault(key,
        new CategoryInstructionsDbo(name, "")).markdown();
    if (!(rgb.equals(edit.previousColor()) || rgb.equals(edit.color()))
        || !(body.equals(edit.before().markdown()) || body.equals(edit.markdown()))) {
      throw new IOException("Conflicting category edits. Inspect the journal.");
    }
    if (edit.markdown().isEmpty()) {
      texts.clear(key);
    } else {
      texts.save(new CategoryInstructionsDbo(name, edit.markdown()));
    }
    final Optional<CardTint> selected = CardTint.fromRgb(edit.color());
    if (selected.isPresent()) {
      colors.save(new CategoryColorDbo(name, selected.get()));
    } else {
      colors.clear(key);
    }
  }

  private Path journal() {
    return directory.resolve("edit.json");
  }
}
