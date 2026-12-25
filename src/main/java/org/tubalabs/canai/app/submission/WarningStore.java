package org.tubalabs.canai.app.submission;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

@RequiredArgsConstructor
final class WarningStore {
  private static final JsonMapper JSON = new JsonMapper();
  private final CanaiRuntimeDirectory runtime;
  private final String scope;

  private Path folder() {
    return runtime.path().resolve("prompt-warnings").resolve(scope);
  }

  List<PromptWarningDbo> list() throws IOException {
    final RepositoryFiles files = new RepositoryFiles(runtime.path());
    final Path directory = folder();
    final List<PromptWarningDbo> warnings = new ArrayList<>();
    if (files.directory(directory)) {
      for (final Path path : files.entries(directory)) {
        if (path.getFileName().toString().endsWith(".json") && files.regular(path)) {
          final PromptWarningDbo item = JSON.readValue(files.text(path), PromptWarningDbo.class);
          if (!item.ignored()) {
            warnings.add(item);
          }
        }
      }
    }
    return List.copyOf(warnings);
  }

  void save(PromptWarningDbo warning) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(runtime.path());
    final Path path = folder().resolve(warning.key() + ".json");
    files.createDirectories(path.getParent());
    if (!files.regular(path)
        || !JSON.readValue(files.text(path), PromptWarningDbo.class).ignored()) {
      files.writeText(path, JSON.writeValueAsString(warning));
    }
  }

}
