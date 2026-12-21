package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer.Span;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@Service
@RequiredArgsConstructor
@Slf4j
class BoardTicketCancellation {
  private final TicketCleanupPolicy cleanup;
  private final BoardPromptManager prompts;
  private final TicketHarnessRunner runner;
  private final TicketStageHooks hooks;

  void process(TicketExecution execution, Path board) throws IOException {
    final TicketGitRepoStorage store = execution.store();
    final Optional<TicketCancellationDbo> job = store.cancellations().current(execution.id());
    final Optional<EngineChoice> chosen = cleanup.engine(execution.board());
    if (job.isEmpty() || chosen.isEmpty()) {
      return;
    }
    final TicketCancellationDbo queued = job.orElseThrow();
    final long entry = TicketStepHistory.transition(execution).ticketVersion();
    final Optional<TicketPromptResponseDbo> saved = queued.exchange()
        .flatMap(exchange -> store.promptResponses().find(queued.ticketId(), exchange))
        .filter(TicketPromptResponseDbo::successfullyCalled);
    if (saved.isPresent()) {
      final TicketPromptResponseDbo response = saved.orElseThrow();
      final TicketPromptRequestDbo request = store.prompts().find(queued.ticketId(), response.id())
          .orElseThrow();
      try {
        finish(execution, board, entry, request,
            prompts.validateSaved(request, response.message()));
      } catch (final InvalidPromptReplyException e) {
        invalid(execution, request, e);
      }
      return;
    }
    launch(execution, board, entry, queued, chosen.orElseThrow());
  }

  private void launch(TicketExecution execution, Path board, long entry,
      TicketCancellationDbo queued, EngineChoice engine) throws IOException {
    final TicketGitRepoStorage store = execution.store();
    final Optional<String> unsafe = TicketCleanupPolicy.cleanupScope(
        cleanup.branches(execution.board()), store.metadata(queued.ticketId()));
    final String phase = queued.stoppedStep().map(TicketSubState::name).orElse("interview");
    final PromptWork work = PromptWork.builder()
        .reason(Optional.of("The user requested cancellation during " + phase + ".")).build();
    final RenderedPrompt prompt;
    final Optional<TicketPromptRequestDbo> claimed;
    try (final Span ignored = execution.timer().measure(Phase.PROMPT)) {
      prompt = prompts.forBoard(execution.board()).render(PromptType.CANCEL,
          new PromptInput.Saved(queued.ticketId(), work));
      claimed =
          execution.owned(() -> store.cancellations().claim(queued, engine, prompt));
    }
    if (claimed.isEmpty()) {
      return;
    }
    final TicketPromptRequestDbo request = claimed.orElseThrow();
    if (unsafe.isPresent()) {
      execution.preparation().record(execution, request, Optional.empty());
      final String explanation = unsafe.orElseThrow();
      final TicketDiagnosticDbo diagnostic = AttemptDiagnostics.cleanup(request)
          .failure(Origin.CLEANUP, "CLEANUP_SCOPE_UNSAFE", "Check cleanup scope")
          .expected("Configured board branches distinct from the ticket branch.")
          .observed(explanation).completed("Request saved. Cleanup not started.")
          .uncertainty("No cleanup attempted.").build();
      execution.record(TicketHarnessRunner.failed(request, explanation), Optional.of(diagnostic));
      fail(execution, request, State.FAILED, explanation, Optional.empty());
      return;
    }
    hooks.run(execution, TicketHook.BEGIN_CANCELLATION, entry, board, work);
    TicketExecution.checkInterrupted();
    execute(execution, board, entry, prompt, request);
  }

  private void execute(TicketExecution execution, Path board, long entry, RenderedPrompt prompt,
      TicketPromptRequestDbo request) {
    final PromptReply reply;
    try {
      reply = runner.run(execution, prompt, request, Access.REPOSITORY_CLEANUP, board,
          AttemptDiagnostics.cleanup(request));
    } catch (final InvalidPromptReplyException e) {
      invalid(execution, request, e);
      return;
    } catch (final AgentException e) {
      TicketExecution.checkInterrupted();
      fail(execution, request, State.FAILED, "The cleanup harness could not finish.",
          Optional.empty());
      log.warn("Ticket cleanup failed for {}", request.ticketId(), e);
      return;
    }
    finish(execution, board, entry, request, reply);
  }

  private void finish(TicketExecution execution, Path board, long entry,
      TicketPromptRequestDbo request, PromptReply reply) {
    if (reply instanceof PromptReply.Cancellation canceled) {
      hooks.run(execution, TicketHook.END_CANCELLATION, entry, board, PromptWork.empty());
      TicketExecution.checkInterrupted();
      execution.owned(() -> {
        execution.store().cancellations().complete(request, canceled);
        return null;
      });
    } else if (reply instanceof PromptReply.Failure failure) {
      final String explanation = failure.progress().isBlank() ? failure.reason()
          : failure.reason() + "\n\n" + failure.progress();
      fail(execution, request, State.FAILED, explanation,
          Optional.of(AttemptDiagnostics.cleanup(request).agent(failure)));
    }
  }

  private static void invalid(TicketExecution execution, TicketPromptRequestDbo request,
      InvalidPromptReplyException error) {
    final TicketDiagnosticDbo diagnostic = AttemptDiagnostics.cleanup(request)
        .invalid(error.violation());
    fail(execution, request, State.INVALID_REPLY, diagnostic.observed() + " Expected "
        + diagnostic.expected(), Optional.of(diagnostic));
  }

  private static void fail(TicketExecution execution, TicketPromptRequestDbo request, State state,
      String explanation, Optional<TicketDiagnosticDbo> diagnostic) {
    execution.owned(() -> {
      execution.store().cancellations().fail(request, state, explanation, diagnostic);
      return null;
    });
  }
}
