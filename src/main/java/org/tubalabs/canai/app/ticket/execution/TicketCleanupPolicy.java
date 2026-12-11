package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;

@Component
@RequiredArgsConstructor
class TicketCleanupPolicy {
  private final BoardSettingsManager settings;
  private final HarnessRegistry harnesses;

  BoardBranches branches(BoardBaseDbo board) throws IOException {
    return settings.loadBranches(board);
  }

  Optional<EngineChoice> engine(BoardBaseDbo board) throws IOException {
    return settings.loadTicketDefaults(board).suggestedWithdrawTicketEngine()
        .filter(this::cleanupAvailable);
  }

  static Optional<String> cleanupScope(BoardBranches branches, TicketMetadata ticket) {
    if (branches.testingBranch().isEmpty() || branches.deploymentBranch().isEmpty()) {
      return Optional.of("Set the testing and deployment branches in Board Settings.");
    }
    final String branch = ticket.branchName().isEmpty()
        ? TicketBranchName.NAMESPACE + ticket.id().value() : ticket.branchName();
    if (branches.testingBranch().equals(Optional.of(branch))
        || branches.deploymentBranch().equals(Optional.of(branch))) {
      return Optional.of("The ticket branch matches a board branch. Review the branch settings.");
    }
    return Optional.empty();
  }

  private boolean cleanupAvailable(EngineChoice engine) {
    return harnesses.find(engine.harness()).filter(Harness::supportsRepositoryCleanup)
        .filter(Harness::enabled).isPresent();
  }
}
