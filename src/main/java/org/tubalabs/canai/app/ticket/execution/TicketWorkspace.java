package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardReadiness.Source;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Invocation;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;
import org.tubalabs.canai.integration.git.MergeRefs;

@Component
@RequiredArgsConstructor
@Slf4j
class TicketWorkspace {
  private final CanaiRuntimeDirectory runtime;
  private final GitTicketWorkspace git;
  private final TicketStepAttempts attempts;

  static Path directory(CanaiRuntimeDirectory runtime, BoardBaseDbo board, TicketId id) {
    return runtime.path().resolve("runs").resolve(board.id()).resolve(id.value())
        .resolve("workspace");
  }

  Optional<Checkout> open(TicketExecution execution, Path board, TicketDbo ticket, Source source,
      boolean starting) throws IOException {
    final Path directory = directory(runtime, execution.board(), ticket.id());
    final String branch = TicketBranchName.forTicket(ticket.metadata());
    final boolean design = ticket.ticketSubState().orElseThrow()
        == TicketStatus.RUNNING.substate().DESIGNING;
    try {
      if (source.branches().testingBranch().filter(branch::equals).isPresent()
          || source.branches().deploymentBranch().filter(branch::equals).isPresent()) {
        throw new GitCheckoutException("The ticket branch matches a board branch.");
      }
      final Checkout checkout = git.open(board, directory, branch, source.commit(), starting);
      if (design && !checkout.head().equals(checkout.base())) {
        throw new GitCheckoutException("The design checkout moved from its starting commit.");
      }
      if (!design && !starting && ticket.responseVersion() == 0) {
        final Optional<TicketMergeDbo> rework = execution.store().merges()
            .find(ticket.id(), TicketMergeDbo.key(ticket.id()))
            .filter(merge -> merge.reworkExchange().isPresent());
        if (rework.isPresent()) {
          final MergeRefs previous = rework.orElseThrow().inputs()
              .filter(refs -> source.branches().testingBranch().filter(refs.targetBranch()::equals)
                  .isPresent()).orElseThrow(() -> new GitCheckoutException(
                      "The testing branch changed before rework."));
          return Optional.of(git.rework(board, checkout, previous, source.commit()));
        }
      }
      return Optional.of(checkout);
    } catch (final GitCheckoutException e) {
      if (Thread.currentThread().isInterrupted()) {
        throw e;
      }
      log.warn("Could not open ticket workspace for {}", ticket.id(), e);
      final Invocation invocation = design
          ? new Invocation(PromptType.DESIGN, PromptWork.empty(), ticket.suggestedDesignEngine(),
              directory, Access.READ_ONLY)
          : new Invocation(PromptType.IMPLEMENTATION, PromptWork.empty(),
              ticket.suggestedImplementationEngine(), directory, Access.WORKSPACE_WRITE);
      attempts.reject(execution, ticket, invocation,
          "Cannot open the ticket checkout. Check the branch and the run log.");
      return Optional.empty();
    }
  }
}
