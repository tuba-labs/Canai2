package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitWorkspaceCleanup;
import org.tubalabs.canai.integration.github.GitHubAppException;

@Service
@RequiredArgsConstructor
@Slf4j
class BoardTicketCancellation {
  private final TicketCleanupPolicy cleanup;
  private final BoardPromptManager prompts;
  private final TicketStageHooks hooks;
  private final CanaiRuntimeDirectory runtime;
  private final GitWorkspaceCleanup workspaces;

  void process(TicketExecution execution, Path board) throws IOException {
    final Optional<TicketCancellationDbo> current =
        execution.store().cancellations().current(execution.id());
    if (current.isEmpty() || current.orElseThrow().failed()) {
      return;
    }
    final TicketCancellationDbo job = current.orElseThrow();
    final long entry = TicketStepHistory.transition(execution).ticketVersion();
    final PromptWork work = PromptWork.builder().reason(Optional.of(
        "The user requested cancellation.")).build();
    hooks.run(execution, TicketHook.BEGIN_CANCELLATION, entry, board, work);
    TicketExecution.checkInterrupted();
    final Optional<String> published;
    try {
      published = cleanup.published(execution, board);
    } catch (final GitCheckoutException | GitHubAppException | IOException failure) {
      TicketExecution.checkInterrupted();
      blocked(execution, job, work, failure.getMessage());
      return;
    }
    final String branch = TicketBranchName.forTicket(execution.ticket().metadata());
    hooks.run(execution, TicketHook.END_CANCELLATION, entry, board, work);
    TicketExecution.checkInterrupted();
    synchronized (execution.store().dependencies()) {
      execution.owned(() -> {
        execution.store().cancellations().archive(job, published);
        return null;
      });
    }
    try {
      workspaces.discard(TicketWorkspace.directory(runtime, execution.board(), execution.id()),
          branch);
    } catch (final IOException | RuntimeException failure) {
      log.warn("Could not remove canceled ticket workspace for {}", execution.id(), failure);
    }
  }

  // Use the existing preparation-failure history and retry controls. No agent is launched.
  private void blocked(TicketExecution execution, TicketCancellationDbo job, PromptWork work,
      String reason) throws IOException {
    final RenderedPrompt prompt = prompts.forBoard(execution.board()).render(PromptType.CANCEL,
        new PromptInput.Saved(job.ticketId(), work));
    final Optional<TicketPromptRequestDbo> claim = execution.owned(() ->
        execution.store().cancellations().claim(job,
            execution.ticket().suggestedImplementationEngine(), prompt));
    if (claim.isEmpty()) {
      return;
    }
    final TicketPromptRequestDbo request = claim.orElseThrow();
    final String explanation = "Could not confirm publication on testing. " + reason;
    final TicketDiagnosticDbo diagnostic = AttemptDiagnostics.cleanup(request)
        .failure(Origin.CLEANUP, "CLEANUP_SCOPE_UNSAFE", "Check publication on testing")
        .expected("Verified ticket merges on the configured testing branch.")
        .observed(explanation).completed("Ticket and workspace retained.")
        .uncertainty("Publication could not be confirmed.").build();
    execution.record(TicketHarnessRunner.failed(request, explanation), Optional.of(diagnostic));
    execution.owned(() -> {
      execution.store().cancellations().fail(request, State.FAILED, explanation);
      return null;
    });
  }
}
