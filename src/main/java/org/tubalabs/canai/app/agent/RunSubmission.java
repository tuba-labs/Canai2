package org.tubalabs.canai.app.agent;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.RepositoryFork;

/** Execution contract. Board and ticket are opaque correlation keys for receipts. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RunSubmission(
    @NonNull UUID id, @NonNull String board, @NonNull String ticket,
    @NonNull EngineChoice engine, @NonNull String prompt,
    @NonNull String workspace, @NonNull String directory,
    @NonNull HarnessRequest.Access access, @NonNull HarnessRequest.Operation operation,
    @NonNull Duration timeout, boolean steering, @NonNull Optional<McpGrant> mcp,
    @NonNull Optional<RepositoryFork> repositoryFork,
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean leaveWorkOpen) {

  /** The application grants permissions and pins the registration for this run. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record McpGrant(@NonNull String registration, @NonNull Optional<String> revision,
                         boolean leases, boolean testing) {
  }

  HarnessRequest invocation() {
    return new HarnessRequest(engine, prompt, Path.of(workspace),
        Path.of(directory), access, update -> {}, Optional.empty(), Optional.empty(),
        Optional.empty(), operation).toBuilder().repositoryFork(repositoryFork)
        .leaveWorkOpen(leaveWorkOpen).build();
  }
}
