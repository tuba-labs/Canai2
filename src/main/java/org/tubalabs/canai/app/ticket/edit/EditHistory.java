package org.tubalabs.canai.app.ticket.edit;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

@Component
@RequiredArgsConstructor
class EditHistory {
  private final CanaiRuntimeDirectory runtime;

  Session begin(BoardBaseDbo board) throws IOException {
    final Path path = runtime.runs().resolve(board.id()).resolve("ticket-edits")
        .resolve(UUID.randomUUID().toString());
    final RepositoryFiles files = new RepositoryFiles(runtime.path());
    files.createDirectories(path);
    return new Session(files, path);
  }

  record Session(RepositoryFiles files, Path path) {
    void save(String name, Object value) throws IOException {
      files.writeText(path.resolve(name + ".json"), AgentJson.encode(value));
    }
  }
}
