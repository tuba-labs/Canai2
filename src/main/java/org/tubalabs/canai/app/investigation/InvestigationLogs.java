package org.tubalabs.canai.app.investigation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

@Component
@RequiredArgsConstructor
class InvestigationLogs {
  private final CanaiRuntimeDirectory runtime;

  Path directory(BoardBaseDbo board, UUID id) throws IOException {
    final Path directory = runtime.path().resolve("runs").resolve(board.id())
        .resolve("investigations").resolve(id.toString());
    new RepositoryFiles(runtime.path()).createDirectories(directory);
    return directory;
  }

  void delete(BoardBaseDbo board, UUID id) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(runtime.path());
    final Path directory = directory(board, id);
    for (final Path run : files.entries(directory)) {
      files.requireDirectory(run);
      for (final Path file : files.entries(run)) {
        files.requireFile(file);
        Files.delete(file);
      }
      Files.delete(run);
    }
    Files.delete(directory);
  }
}
