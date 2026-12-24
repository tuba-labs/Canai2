package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitMerges;

@Component
@RequiredArgsConstructor
class TicketCleanupPolicy {
  private final BoardSettingsManager settings;
  private final BoardBaseService boards;
  private final GitMerges git;

  Optional<String> published(TicketExecution execution, Path board) throws IOException {
    final TicketDbo ticket = execution.ticket();
    final BoardBranches branches = settings.loadBranches(execution.board());
    if (branches.testingBranch().filter(TicketBranchName.forTicket(ticket.metadata())::equals)
        .isPresent()) {
      throw new GitCheckoutException("The ticket branch matches a board branch.");
    }
    final Optional<TicketMergeDbo> active = execution.store().merges()
        .find(ticket.id(), TicketMergeDbo.key(ticket.id()));
    Optional<String> tested = Optional.empty();
    for (int i = 1; i <= ticket.responseVersion(); i++) {
      if (execution.store().reviewOnly(ticket.id(), i)) {
        continue;
      }
      final TicketMergeDbo merge = execution.store().tested(ticket.id(), i)
          .orElseThrow(GitFailure.TESTED_MERGE_MISSING::failure);
      TicketMergePlan.checkBranches(branches, ticket, merge.inputs()
          .orElseThrow(GitFailure.TESTED_MERGE_MISSING::failure));
      tested = merge.verified();
    }
    // Verification is checkpointed before the push. A lost acknowledgement can leave
    // the latest merge on testing without a new test iteration on the board.
    final Optional<String> verified = active.flatMap(TicketMergeDbo::verified);
    if (verified.isEmpty() || verified.equals(tested)) {
      return tested;
    }
    TicketMergePlan.checkBranches(branches, ticket, active.orElseThrow().inputs().orElseThrow());
    final String tip = git.fetch(board, boards.remote(execution.board()),
        TicketMergePlan.testingBranch(branches, ticket));
    final String commit = verified.orElseThrow();
    return tip.equals(commit) || git.includes(board, tip, commit) ? verified : tested;
  }
}
