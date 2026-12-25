package org.tubalabs.canai.app.agent;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.RepositoryFork;

/** No credentials, callbacks or resumable task sessions cross this boundary. */
public record RunSubmission(BoardBaseDbo board, TicketPromptRequestDbo request, String workspace,
                            String directory, HarnessRequest.Access access,
                            HarnessRequest.Operation operation, Duration timeout,
                            @JsonInclude(JsonInclude.Include.NON_ABSENT)
                            Optional<RepositoryFork> repositoryFork) {
  public RunSubmission(BoardBaseDbo board, TicketPromptRequestDbo request, String workspace,
      String directory, HarnessRequest.Access access, HarnessRequest.Operation operation,
      Duration timeout) {
    this(board, request, workspace, directory, access, operation, timeout, Optional.empty());
  }

  public RunSubmission {
    if (request.type().fragment()) {
      throw new IllegalArgumentException("Cannot submit a shared prompt fragment.");
    }
    repositoryFork = repositoryFork == null ? Optional.empty() : repositoryFork;
    if (repositoryFork.isPresent() && (operation != HarnessRequest.Operation.IMPLEMENTATION
        || request.type().operation() != operation
        || access != HarnessRequest.Access.WORKSPACE_WRITE
        || !"codex".equals(request.requestedEngine().harness()))) {
      throw new IllegalArgumentException("Only implementation can inherit a repository map.");
    }
  }

  public static RunSubmission of(BoardBaseDbo board, TicketPromptRequestDbo exchange,
      HarnessRequest invocation, Duration timeout) {
    if (!invocation.prompt().equals(exchange.message())
        || !invocation.choice().equals(exchange.requestedEngine())
        || invocation.mcp().isPresent() || invocation.thread().isPresent()
        || invocation.responseText().isPresent()) {
      throw new IllegalArgumentException("Expected a fresh ticket invocation.");
    }
    return new RunSubmission(board, exchange, invocation.workspace().toAbsolutePath().toString(),
        invocation.runDirectory().toAbsolutePath().toString(), invocation.access(),
        invocation.operation(), timeout, invocation.repositoryFork());
  }

  public UUID id() {
    return request.id();
  }

  HarnessRequest invocation() {
    return new HarnessRequest(request.requestedEngine(), request.message(), Path.of(workspace),
        Path.of(directory), access, update -> {}, Optional.empty(), Optional.empty(),
        Optional.empty(), operation).toBuilder().repositoryFork(repositoryFork).build();
  }
}
