package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Invocation;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;

@Component
@RequiredArgsConstructor
@Slf4j
class TicketImplementation {
  private final BoardSettingsManager settings;
  private final TicketStepAttempts attempts;
  private final TicketStepHistory history;
  private final TicketStageHooks hooks;
  private final GitTicketWorkspace git;
  private final CanaiRuntimeDirectory runtime;

  void run(TicketExecution execution, Path board) throws IOException {
    final TicketDbo ticket = execution.ticket();
    final long entry = TicketStepHistory.transition(execution).ticketVersion();
    final Path directory = runtime.path().resolve("runs").resolve(execution.board().id())
        .resolve(ticket.id().value()).resolve("workspace");
    final boolean resuming = Files.isDirectory(directory)
        && TicketStepHistory.hasAttempts(execution, ticket);
    final PromptType type = resuming ? PromptType.IMPLEMENTATION_RESUME : PromptType.IMPLEMENTATION;
    final PromptWork work = PromptWork.builder().progress(history.progress(execution, ticket))
        .boardCheckout(Optional.of(board.toString())).build();
    final Checkout checkout;
    try {
      checkout = open(execution, board, directory, ticket);
    } catch (final GitCheckoutException e) {
      if (Thread.currentThread().isInterrupted()) {
        throw e;
      }
      log.warn("Could not open the implementation workspace for {}", ticket.id(), e);
      attempts.reject(execution, ticket, invocation(ticket, type, work, directory),
          "Canai could not open the ticket branch. Check the deployment branch and the run log.");
      return;
    }
    final PromptWork context = work.toBuilder().sourceRef(Optional.of(checkout.head())).build();
    hooks.run(execution, TicketHook.BEGIN_IMPLEMENTATION, entry, directory, context);
    TicketExecution.checkInterrupted();
    final Optional<Result> result =
        attempts.obtain(execution, ticket, invocation(ticket, type, context, directory));
    if (result.isPresent()) {
      apply(execution, board, checkout, entry, context, result.orElseThrow());
    }
  }

  private Checkout open(TicketExecution execution, Path board, Path directory, TicketDbo ticket)
      throws IOException {
    final BoardBranches branches = settings.loadBranches(execution.board());
    final String branch = ticket.branchName().isEmpty()
        ? TicketBranchName.NAMESPACE + ticket.id().value() : ticket.branchName();
    if (branches.testingBranch().filter(branch::equals).isPresent()) {
      throw new GitCheckoutException("The ticket branch is the testing branch.");
    }
    return git.open(board, directory, branch, branches.deploymentBranch()
        .orElseThrow(() -> new GitCheckoutException("Set the board's deployment branch.")));
  }

  private void apply(TicketExecution execution, Path board, Checkout checkout, long entry,
      PromptWork context, Result result) {
    if (!(result.reply() instanceof PromptReply.Implementation)) {
      TicketStepOutcome.park(execution, result);
      return;
    }
    try {
      execution.owned(() -> null);
      git.publish(board, checkout, "Implement ticket " + execution.id().value());
    } catch (final GitCheckoutException e) {
      if (Thread.currentThread().isInterrupted()) {
        throw e;
      }
      log.warn("Could not publish the implementation for {}", execution.id(), e);
      TicketStepOutcome.fail(execution, result,
          "Canai could not verify and publish the ticket branch. See the run log.");
      return;
    }
    hooks.run(execution, TicketHook.END_IMPLEMENTATION, entry, checkout.directory(), context);
    TicketExecution.checkInterrupted();
    final TicketDbo test = execution.owned(() -> execution.store().tickets().saveTicket(
        execution.ticket().toBuilder().status(TicketStatus.TEST).ticketSubState(Optional.empty())
            .ready(false).build()));
    hooks.run(execution, TicketHook.BEGIN_MANUAL_TEST, test.version(), checkout.directory(),
        context);
  }

  private static Invocation invocation(TicketDbo ticket, PromptType type, PromptWork work,
      Path directory) {
    return new Invocation(type, work, ticket.suggestedImplementationEngine(), directory,
        Access.WORKSPACE_WRITE);
  }
}
