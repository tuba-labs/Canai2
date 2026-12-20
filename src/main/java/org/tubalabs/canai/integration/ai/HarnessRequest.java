package org.tubalabs.canai.integration.ai;

import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.integration.node.NodeTools;

/** The caller supplies an existing workspace and a unique run directory for each attempt. */
@Builder(toBuilder = true)
public record HarnessRequest(
    @NonNull EngineChoice choice,
    @NonNull String prompt,
    @NonNull Path workspace,
    @NonNull Path runDirectory,
    @NonNull Access access,
    @NonNull Consumer<HarnessProgress> progress,
    @NonNull Optional<HarnessThread> thread,
    @NonNull Optional<ResponseText> responseText,
    @NonNull Optional<McpConnection> mcp,
    @NonNull Operation operation,
    @NonNull Optional<NodeTools> nodeTools) {
  public HarnessRequest {
    if (nodeTools.isPresent() && access != Access.MATRIX_SDK) {
      throw new IllegalArgumentException("Node tools require the SDK maintenance sandbox.");
    }
    if (access == Access.MATRIX_SDK && (operation != Operation.PROMPT || thread.isPresent()
        || responseText.isPresent() || mcp.isPresent() || !"codex".equals(choice.harness()))) {
      throw new IllegalArgumentException("SDK maintenance requires a fresh, standalone Codex run.");
    }
    if (operation == Operation.IMPLEMENTATION && (access != Access.WORKSPACE_WRITE
        || runDirectory.toAbsolutePath().normalize().startsWith(workspace.toAbsolutePath()
            .normalize()))) {
      throw new IllegalArgumentException(
          "Implementation outputs require a separate run directory.");
    }
    if (operation == Operation.COMPACT && (access != Access.READ_ONLY || !prompt.isEmpty()
        || responseText.isPresent() || thread.filter(saved -> !saved.fork()).isEmpty())) {
      throw new IllegalArgumentException("Compaction requires a read-only, resumed thread.");
    }
  }

  public HarnessRequest(EngineChoice choice, String prompt, Path workspace, Path runDirectory,
      Access access, Consumer<HarnessProgress> progress, Optional<HarnessThread> thread,
      Optional<ResponseText> responseText, Optional<McpConnection> mcp, Operation operation) {
    this(choice, prompt, workspace, runDirectory, access, progress, thread, responseText, mcp,
        operation, Optional.empty());
  }

  public static HarnessRequest compact(EngineChoice choice, Path workspace, Path runDirectory,
      Consumer<HarnessProgress> progress, UUID thread) {
    return new HarnessRequest(choice, "", workspace, runDirectory, Access.READ_ONLY, progress,
        Optional.of(new HarnessThread(thread, false)), Optional.empty(), Optional.empty(),
        Operation.COMPACT);
  }

  public HarnessRequest(EngineChoice choice, String prompt, Path workspace, Path runDirectory,
      Access access, Consumer<HarnessProgress> progress, Optional<HarnessThread> thread,
      Optional<ResponseText> responseText, Optional<McpConnection> mcp) {
    this(choice, prompt, workspace, runDirectory, access, progress, thread, responseText, mcp,
        Operation.PROMPT);
  }

  public HarnessRequest(EngineChoice choice, String prompt, Path workspace, Path runDirectory,
      Access access, Consumer<HarnessProgress> progress, Optional<HarnessThread> thread,
      Optional<ResponseText> responseText) {
    this(choice, prompt, workspace, runDirectory, access, progress, thread, responseText,
        Optional.empty());
  }

  public HarnessRequest(EngineChoice choice, String prompt, Path workspace, Path runDirectory,
      Access access, Consumer<HarnessProgress> progress, Optional<HarnessThread> thread) {
    this(choice, prompt, workspace, runDirectory, access, progress, thread, Optional.empty());
  }

  public HarnessRequest withMcp(McpConnection connection) {
    return toBuilder().mcp(Optional.of(connection)).build();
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

  public Optional<Path> reportDirectory() {
    return operation == Operation.IMPLEMENTATION
        ? Optional.of(reportDirectory(runDirectory)) : Optional.empty();
  }

  public static Path reportDirectory(Path runDirectory) {
    return runDirectory.resolve("report");
  }

  public enum Operation {
    PROMPT, IMPLEMENTATION, COMPACT
  }

  public enum Access {
    READ_ONLY, WORKSPACE_WRITE, REPOSITORY_CLEANUP, MATRIX_SDK
  }

  /** Ordered, provisional text. A different message ID starts a new candidate response. */
  @FunctionalInterface
  public interface ResponseText {
    void append(String messageId, String delta);
  }
}
