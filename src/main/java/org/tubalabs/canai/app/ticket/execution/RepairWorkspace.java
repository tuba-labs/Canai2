package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import org.tubalabs.canai.app.board.data.BoardReadiness.Source;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo.Operation;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Derived exclusively from local registration, saved ticket identity and fresh branch checks. */
record RepairWorkspace(GitTicketWorkspace git, Path board, Path directory, String branch,
                       Source source, TicketDiagnosticDbo failure, boolean exists) {
  static RepairWorkspace inspect(TicketExecution execution, TicketRepairDbo attempt,
      GitTicketWorkspace git, Path board, CanaiRuntimeDirectory runtime, Source source)
      throws IOException {
    final TicketMetadata ticket = execution.ticket().metadata();
    final String branch = TicketBranchName.forTicket(ticket);
    if (source.branches().testingBranch().filter(branch::equals).isPresent()) {
      throw GitFailure.BRANCH_COLLISION.failure();
    }
    final Path directory = TicketWorkspace.directory(runtime, execution.board(), ticket.id());
    final RepositoryFiles files = new RepositoryFiles(runtime.path());
    final boolean exists = files.directory(directory);
    if (exists) {
      files.requireDirectory(directory.resolve(".git"));
    }
    final TicketDiagnosticDbo failure = execution.store().prompts()
        .diagnostic(ticket.id(), attempt.blocker()).orElseThrow();
    if (attempt.operation() == Operation.CHECKOUT && !exists) {
      throw new RepairStopped("Ticket checkout missing. Review the workspace before retrying.");
    }
    return new RepairWorkspace(git, board, directory, branch, source, failure, exists);
  }

  Path inspectionRoot() {
    return exists ? directory : board;
  }

  Checkout reopen(Operation operation) {
    if (git.refreshBlocker(directory).isPresent()) {
      throw new RepairStopped("Unfinished Git work or local changes found. "
          + "Review the workspace before choosing Retry.");
    }
    if (operation == Operation.CHECKOUT) {
      git.restoreBase(board, directory, branch);
    }
    final Checkout checkout = git.open(board, directory, branch, source.commit(), false,
        Optional.empty());
    if (!checkout.branch().equals(branch) || !checkout.directory().equals(directory)
        || failure.stage() == TicketStatus.RUNNING.substate().DESIGNING
            && !checkout.head().equals(checkout.base())
        || operation != Operation.CHECKOUT
            && !failure.sourceRevision().equals(Optional.of(checkout.head()))) {
      throw GitFailure.CHECKPOINT_CHANGED.failure();
    }
    git.verifyRepair(board, checkout);
    return checkout;
  }

  Checkout combine(TicketExecution execution) {
    final MergeRefs refs = execution.store().merges()
        .find(execution.id(), TicketMergeDbo.key(execution.id()))
        .flatMap(TicketMergeDbo::inputs).orElseThrow();
    if (!refs.sourceBranch().equals(branch)
        || source.branches().testingBranch().filter(refs.targetBranch()::equals).isEmpty()) {
      throw GitFailure.REWORK_INPUT_CHANGED.failure();
    }
    final Checkout checkout = git.rework(board, reopen(Operation.BUILD), refs, source.commit());
    if (!checkout.reworkTarget().equals(Optional.of(source.commit()))
        || !checkout.head().equals(refs.source()) || !checkout.directory().equals(directory)
        || !checkout.branch().equals(branch)) {
      throw GitFailure.REWORK_INPUT_CHANGED.failure();
    }
    git.verifyRepair(board, checkout);
    return checkout;
  }
}
