package org.tubalabs.canai.app.ticket.cleanup;

import java.io.IOException;
import java.nio.file.Path;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardProjectTrust;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.git.WorkspacePool;

@Component
@RequiredArgsConstructor
public final class WorkspacePools {
  private final CanaiRuntimeDirectory runtime;
  private final BoardSettingsManager settings;
  private final BoardProjectTrust trust;

  public WorkspacePool forBoard(BoardBaseDbo board, Path source) throws IOException {
    final int saved = settings.boardOverrides(board).idleWorkspaceLimit();
    final int parallelTickets = settings.loadScheduling().writeParallelism().orElseThrow();
    return new WorkspacePool(runtime.runs().resolve(board.id()), source, board.gitPath(),
        Math.min(saved, parallelTickets), trust);
  }
}
