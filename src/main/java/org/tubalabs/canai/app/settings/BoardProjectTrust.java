package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.ai.codex.trust.CodexTrust;
import org.tubalabs.canai.integration.ai.codex.trust.CodexTrust.State;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.WorkspacePool;
import org.tubalabs.canai.tools.RepositoryFiles;

@Service
@RequiredArgsConstructor
public final class BoardProjectTrust implements WorkspacePool.Trust {
  public static final class WorkspaceFailure extends GitCheckoutException {
    WorkspaceFailure(Exception cause) {
      super("Could not apply Codex trust. " + HELP, cause);
    }
  }

  public static final String HELP = "Check the local Codex config.toml syntax, project tables "
      + "and file permissions, then retry in Board settings.";

  private final CanaiRuntimeDirectory runtime;
  private final BoardBaseService boards;
  private final CodexTrust trust;

  public State state(BoardBaseDbo board) {
    try {
      return trust.state(boards.sourceCheckoutDirectory(board));
    } catch (final IOException | RuntimeException failure) {
      return State.UNAVAILABLE;
    }
  }

  public synchronized boolean change(BoardBaseDbo board, boolean grant) {
    try {
      final Path source = boards.sourceCheckoutDirectory(board);
      final Set<Path> paths = new LinkedHashSet<>();
      final Set<Path> idle;
      if (grant) {
        final RepositoryFiles files = new RepositoryFiles(runtime.path());
        files.requireDirectory(source);
        paths.add(source.toRealPath());
        final Path runs = runtime.runs().resolve(board.id());
        idle = WorkspacePool.checkouts(files, runs, source, board.gitPath());
        for (final Path ticket : files.entries(runs)) {
          if (ticket.getFileName().toString().matches("CA-[0-9]{6}-[A-HJ-NP-Z2-9]{6}")) {
            collect(files, ticket, paths, 0);
          }
        }
      } else {
        idle = Set.of();
      }
      trust.change(source, paths, idle, grant);
      return true;
    } catch (final IOException | RuntimeException failure) {
      return false;
    }
  }

  // Only descend into Canai's attempt directories. Never search inside a checkout.
  private void collect(RepositoryFiles files, Path root, Set<Path> paths, int depth)
      throws IOException {
    for (final Path path : files.entries(root)) {
      final String name = path.getFileName().toString();
      if (depth == 0 && Set.of("workspace", "feature", "candidate").contains(name)
          || name.matches("(merge|revert)-[a-f0-9]{40,64}")) {
        files.requireDirectory(path);
        paths.add(path.toRealPath());
      } else if (depth < 3 && name.matches("(rework|refreshed|correction|review)-[a-f0-9-]{36}")) {
        collect(files, path, paths, depth + 1);
      } else if (depth == 0 && name.matches("[a-f0-9-]{36}")
          && files.directory(path.resolve("workspace"))) {
        paths.add(path.resolve("workspace").toRealPath());
      }
    }
  }

  @Override
  public synchronized void idle(Path source, Path checkout, boolean parked) throws IOException {
    if (parked) {
      new RepositoryFiles(runtime.path()).requireDirectory(checkout.resolve(".git"));
    }
    trust.idle(source, checkout, parked);
  }

  public synchronized void inherit(Path source, Path workspace) {
    try {
      new RepositoryFiles(runtime.path()).requireDirectory(workspace);
      trust.inherit(source, workspace.toRealPath());
    } catch (final IOException | RuntimeException failure) {
      throw new WorkspaceFailure(failure);
    }
  }
}
