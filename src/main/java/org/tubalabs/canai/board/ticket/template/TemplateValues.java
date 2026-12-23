package org.tubalabs.canai.board.ticket.template;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Each immutable revision owns ordered, independently stored goal and category values. */
record TemplateValues(RepositoryFiles files, Path directory, String field) {
  void save(UUID revision, List<String> values) throws IOException {
    if (!values.isEmpty()) {
      final Path folder = directory.resolve(revision.toString()).resolve(field);
      files.createDirectories(folder);
      for (int index = 0; index < values.size(); index++) {
        files.writeText(folder.resolve(index + ".txt"), values.get(index));
      }
    }
  }

  List<String> load(UUID revision, int count) throws IOException {
    final List<String> values = new ArrayList<>();
    final Path folder = directory.resolve(revision.toString()).resolve(field);
    for (int index = 0; index < count; index++) {
      values.add(files.text(folder.resolve(index + ".txt")));
    }
    return values;
  }
}
