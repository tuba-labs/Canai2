package org.tubalabs.canai.integration.ai;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer;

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
    Optional<PreparationTimer> timer,
    RunCounters counters,
    Optional<RepositoryFork> repositoryFork,
    Optional<HarnessMedia> media,
    UUID conversation,
    Continuation continuation,
    boolean leaveWorkOpen) {
  /** Opaque application state for a caller that can attach to an existing invocation. */
  public record Continuation(@NonNull UUID id, @NonNull String data, boolean attach) {
  }

  public HarnessRequest(EngineChoice choice, String prompt, Path workspace, Path runDirectory,
      Access access, Consumer<HarnessProgress> progress, Optional<HarnessThread> thread,
      Optional<ResponseText> responseText, Optional<McpConnection> mcp, Operation operation) {
    this(choice, prompt, workspace, runDirectory, access, progress, thread, responseText, mcp,
        operation, Optional.empty(), new RunCounters(), Optional.empty(), Optional.empty(), null,
        null, false);
  }

  public HarnessRequest {
    media = media == null ? Optional.empty() : media;
    repositoryFork = repositoryFork == null ? Optional.empty() : repositoryFork;
    if (repositoryFork.isPresent() && (thread.isPresent()
        || !(operation == Operation.IMPLEMENTATION
        || operation == Operation.PROMPT && access == Access.READ_ONLY))) {
      throw new IllegalArgumentException("Expected a fresh implementation or investigation.");
    }
    counters = counters == null ? new RunCounters() : counters;
    timer = timer == null ? Optional.empty() : timer;
    if (operation == Operation.YOLO_PLAN && (access != Access.READ_ONLY || thread.isPresent())) {
      throw new IllegalArgumentException("YOLO planning requires a fresh read-only invocation.");
    }
    if (leaveWorkOpen && access != Access.YOLO) {
      throw new IllegalArgumentException("Only YOLO execution can leave work open.");
    }
    if (access == Access.YOLO && (!"codex".equals(choice.harness())
        || operation != Operation.PROMPT || thread.isPresent() || mcp.isPresent())) {
      throw new IllegalArgumentException("YOLO requires a new standalone Codex invocation.");
    }
    if (operation == Operation.IMPLEMENTATION && (access != Access.WORKSPACE_WRITE
        || runDirectory.toAbsolutePath().normalize().startsWith(workspace.toAbsolutePath()
            .normalize()))) {
      throw new IllegalArgumentException(
          "Implementation outputs require a separate run directory.");
    }
    if (operation == Operation.DREAM && (access != Access.READ_ONLY || thread.isPresent()
        || responseText.isPresent())) {
      throw new IllegalArgumentException("Dreaming requires a fresh read-only invocation.");
    }
    if (operation == Operation.TEXT_ONLY && (access != Access.READ_ONLY || thread.isPresent()
        || mcp.isPresent() || responseText.isPresent())) {
      throw new IllegalArgumentException("Text-only turns require an isolated read-only request.");
    }
    if (operation == Operation.COMPACT && (access != Access.READ_ONLY || !prompt.isEmpty()
        || responseText.isPresent() || thread.filter(saved -> !saved.fork()).isEmpty())) {
      throw new IllegalArgumentException("Compaction requires a read-only, resumed thread.");
    }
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
    counters.connect(connection.counters());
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

  public boolean interactiveMcp() {
    return access == Access.READ_ONLY && operation == Operation.PROMPT
        && responseText.filter(ResponseText::interactiveMcp).isPresent();
  }

  public boolean interactiveCommands() {
    return interactiveMcp() && responseText.orElseThrow().interactiveCommands();
  }

  public Optional<Path> reportDirectory() {
    return operation.hasReportDirectory()
        ? Optional.of(reportDirectory(runDirectory)) : Optional.empty();
  }

  public static Path reportDirectory(Path runDirectory) {
    return runDirectory.resolve("report");
  }

  public enum Operation {
    PROMPT, IMPLEMENTATION, COMPACT, DREAM, TEXT_ONLY, YOLO_PLAN;

    public boolean hasReportDirectory() {
      return this == IMPLEMENTATION;
    }
  }

  public enum Access {
    READ_ONLY, WORKSPACE_WRITE, REPOSITORY_CLEANUP, YOLO
  }

  /** Ordered, provisional text. A different message ID starts a new candidate response. */
  @FunctionalInterface
  public interface ResponseText {
    void append(String messageId, String delta);

    default boolean interactiveMcp() {
      return false;
    }

    default boolean interactiveCommands() {
      return false;
    }

    default Optional<HarnessInteraction> interaction() {
      return Optional.empty();
    }

    default void approvals(List<ToolApproval> pending, ToolApproval.Decision decision) {
    }

    default void steering(HarnessSteering steering) {
    }

    default void reply(String text) {
    }

    default void reply(UUID id, String text) {
      reply(text);
    }
  }
}
