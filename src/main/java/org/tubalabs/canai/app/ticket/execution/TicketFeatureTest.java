package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardProjectTrust;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Invocation;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer.Span;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.TestingSnapshot;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Both stages use an exported testing tree without a Git directory or writable setup hooks. */
@Component
@RequiredArgsConstructor
class TicketFeatureTest {
  private final TicketStepAttempts attempts;
  private final TicketStepHistory history;
  private final CanaiRuntimeDirectory runtime;
  private final TestingSnapshot snapshots;
  private final BoardProjectTrust trust;

  void run(TicketExecution execution, Path board, TicketDbo ticket, String commit)
      throws IOException {
    final boolean design = ticket.ticketSubState().orElseThrow()
        == TicketStatus.RUNNING.substate().DESIGNING;
    final Path directory = TicketWorkspace.directory(runtime, execution.board(), ticket.id())
        .resolveSibling("feature");
    final PromptWork work = PromptWork.builder().progress(history.progress(execution, ticket))
        .sourceRef(Optional.of(commit))
        .boardCheckout(Optional.of(execution.store().checkout().toString())).build();
    final PromptType type = design ? PromptType.DESIGN : PromptType.TEST_FEATURE;
    final Invocation invocation = new Invocation(type, work,
        design ? ticket.suggestedDesignEngine() : ticket.suggestedImplementationEngine(),
        directory, () -> export(execution, board, commit, directory));
    final Optional<Result> answer = attempts.obtain(execution, ticket, invocation);
    if (answer.isEmpty()) {
      return;
    }
    TicketExecution.checkInterrupted();
    final Result result = answer.orElseThrow();
    if (design && result.reply() instanceof PromptReply.Design plan) {
      execution.owned(() ->
          execution.store().finishDesign(execution.ticket(), plan.designDocument()));
    } else if (!design && result.reply() instanceof PromptReply.FeatureReport) {
      execution.owned(() -> execution.store().tickets().saveTicket(execution.ticket().toBuilder()
          .status(TicketStatus.TEST).ticketSubState(Optional.empty()).ready(false).build()));
    } else {
      TicketStepOutcome.park(execution, result);
    }
  }

  private void export(TicketExecution execution, Path board, String commit, Path directory) {
    try (final Span ignored = execution.timer().measure(Phase.WORKSPACE)) {
      new RepositoryFiles(runtime.path()).createDirectories(directory.getParent());
      snapshots.export(board, commit, directory);
      trust.inherit(board, directory);
    } catch (final IOException e) {
      throw new GitCheckoutException("Could not prepare the read-only testing snapshot.", e);
    }
  }
}
