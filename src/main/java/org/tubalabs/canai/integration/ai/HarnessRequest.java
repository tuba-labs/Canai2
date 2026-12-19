package org.tubalabs.canai.integration.ai;

import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;
import lombok.NonNull;

/** The caller supplies an existing workspace and a unique run directory for each attempt. */
public record HarnessRequest(
    @NonNull EngineChoice choice,
    @NonNull String prompt,
    @NonNull Path workspace,
    @NonNull Path runDirectory,
    @NonNull Access access,
    @NonNull Consumer<HarnessProgress> progress,
    @NonNull Optional<HarnessThread> thread,
    @NonNull Optional<McpConnection> mcp) {
  public HarnessRequest(EngineChoice choice, String prompt, Path workspace, Path runDirectory,
      Access access, Consumer<HarnessProgress> progress, Optional<HarnessThread> thread) {
    this(choice, prompt, workspace, runDirectory, access, progress, thread, Optional.empty());
  }

  public HarnessRequest withMcp(McpConnection connection) {
    return new HarnessRequest(choice, prompt, workspace, runDirectory, access, progress, thread,
        Optional.of(connection));
  }

  public HarnessRequest(EngineChoice choice, String prompt, Path workspace, Path runDirectory,
      Access access, Consumer<HarnessProgress> progress) {
    this(choice, prompt, workspace, runDirectory, access, progress, Optional.empty());
  }

  public HarnessRequest(EngineChoice choice, String prompt, Path workspace, Path runDirectory,
      Access access) {
    this(choice, prompt, workspace, runDirectory, access, update -> {});
  }

  public HarnessRequest(EngineChoice choice, String prompt, Path workspace, Path runDirectory) {
    this(choice, prompt, workspace, runDirectory, Access.READ_ONLY);
  }

  public enum Access {
    READ_ONLY, WORKSPACE_WRITE, REPOSITORY_CLEANUP
  }
}
