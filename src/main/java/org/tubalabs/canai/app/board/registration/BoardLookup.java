package org.tubalabs.canai.app.board.registration;

import java.io.IOException;
import java.util.Optional;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.tools.RepositoryYaml;

public interface BoardLookup {
  Optional<BoardBaseDbo> find(String id) throws IOException;

  static BoardLookup registrations(CanaiRuntimeDirectory runtime) {
    return new BoardBaseStore(runtime, RepositoryYaml.builder().build())::find;
  }
}
