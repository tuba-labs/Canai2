package org.tubalabs.canai.app.ticket.execution;

import java.time.Duration;
import java.util.Optional;
import org.tubalabs.canai.app.agent.RunSubmission;
import org.tubalabs.canai.app.agent.RunSubmission.McpGrant;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessRequest.Operation;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Resolve ticket policy before reserving a service run. */
final class TicketLaunch {
  private TicketLaunch() {
  }

  static RunSubmission prepare(BoardBaseDbo board, TicketPromptRequestDbo request,
      Harness harness, HarnessRequest invocation, Duration timeout) {
    final PromptType type = request.type();
    if (type.fragment()) {
      throw new IllegalArgumentException("Cannot submit a shared prompt fragment.");
    }
    final Access access = invocation.access();
    final Operation operation = invocation.operation();
    if (!invocation.prompt().equals(request.message())
        || !invocation.choice().equals(request.requestedEngine())
        || invocation.mcp().isPresent() || invocation.thread().isPresent()
        || invocation.responseText().isPresent()) {
      throw new IllegalArgumentException("Expected a fresh ticket invocation.");
    }
    if (invocation.repositoryFork().isPresent() && (operation != Operation.IMPLEMENTATION
        || type.operation() != operation || access != Access.WORKSPACE_WRITE
        || !"codex".equals(invocation.choice().harness()))) {
      throw new IllegalArgumentException("Only implementation can inherit a repository map.");
    }
    final boolean steering = type.supportsSteering() && access == type.access()
        && operation == type.operation();
    final boolean leases = type.allowsResourceLeases(access);
    final Optional<McpGrant> grant = type.connectsBoard(harness, access, operation)
        ? Optional.of(new McpGrant(BoardMcpAccess.registration(board), request.contextRevision(),
            leases, leases && request.usesTestingTools())) : Optional.empty();
    return new RunSubmission(request.id(), board.id(), request.ticketId().value(),
        invocation.choice(), invocation.prompt(), invocation.workspace().toAbsolutePath().toString(),
        invocation.runDirectory().toAbsolutePath().toString(), access, operation, timeout, steering,
        grant, invocation.repositoryFork(), invocation.leaveWorkOpen());
  }
}
