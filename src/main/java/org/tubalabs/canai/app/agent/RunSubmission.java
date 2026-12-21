package org.tubalabs.canai.app.agent;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.HarnessRequest;

/** A ticket turn without process credentials, callbacks or provider session identity. */
public record RunSubmission(BoardBaseDbo board, TicketPromptRequestDbo request, String workspace,
                            String directory, HarnessRequest.Access access,
                            HarnessRequest.Operation operation, Duration timeout) {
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
        invocation.operation(), timeout);
  }

  public UUID id() {
    return request.id();
  }

  HarnessRequest invocation() {
    return new HarnessRequest(request.requestedEngine(), request.message(), Path.of(workspace),
        Path.of(directory), access, update -> {}, Optional.empty(), Optional.empty(),
        Optional.empty(), operation);
  }
}
