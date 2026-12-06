package org.tubalabs.canai.app;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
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
  private final BoardSettingsManager settings;
  private final BoardPromptManager prompts;
  private final HarnessRegistry harnesses;
  private final TicketHarnessRunner runner;
  private final TicketStageHooks hooks;

  Optional<EngineChoice> engine(BoardBaseDbo board) throws IOException {
    return settings.loadTicketDefaults(board).suggestedWithdrawTicketEngine()
        .filter(this::cleanupAvailable);
  }

  void process(TicketExecution execution, Path board) throws IOException {
    final TicketGitRepoStorage store = execution.store();
    final Optional<TicketCancellationDbo> job = store.cancellations().current(execution.id());
    final Optional<EngineChoice> chosen = engine(execution.board());
    if (job.isEmpty() || chosen.isEmpty()) {
      return;
    }
    final TicketCancellationDbo queued = job.orElseThrow();
    final long entry = TicketStepAttempts.transition(execution).ticketVersion();
    final Optional<TicketPromptResponseDbo> saved = queued.exchange()
        .flatMap(exchange -> store.promptResponses().find(queued.ticketId(), exchange))
        .filter(TicketPromptResponseDbo::successfullyCalled);
    if (saved.isPresent()) {
      final TicketPromptResponseDbo response = saved.orElseThrow();
      final TicketPromptRequestDbo request = store.prompts().find(queued.ticketId(), response.id())
          .orElseThrow();
      try {
        finish(execution, board, entry, request,
            prompts.validateSaved(PromptType.CANCEL, response.message()));
      } catch (final InvalidPromptReplyException e) {
        fail(execution, request, State.INVALID_REPLY, e.getMessage());
      }
      return;
    }
    launch(execution, board, entry, queued, chosen.orElseThrow());
  }

  private boolean cleanupAvailable(EngineChoice engine) {
    return harnesses.find(engine.harness()).filter(Harness::supportsRepositoryCleanup)
        .filter(Harness::enabled).isPresent();
  }

  private void launch(TicketExecution execution, Path board, long entry,
      TicketCancellationDbo queued, EngineChoice engine) throws IOException {
    final TicketGitRepoStorage store = execution.store();
    final Optional<String> unsafe = cleanupScope(settings.loadBranches(execution.board()),
        store.metadata(queued.ticketId()));
    final String phase = queued.stoppedStep().map(TicketSubState::name).orElse("interview");
    final PromptWork work = PromptWork.builder()
        .reason(Optional.of("The user requested cancellation during " + phase + ".")).build();
    final RenderedPrompt prompt = prompts.forBoard(execution.board()).render(PromptType.CANCEL,
        new PromptInput.Saved(queued.ticketId(), work));
    final Optional<TicketPromptRequestDbo> claimed =
        execution.owned(() -> store.cancellations().claim(queued, engine, prompt));
    if (claimed.isEmpty()) {
      return;
    }
    final TicketPromptRequestDbo request = claimed.orElseThrow();
    if (unsafe.isPresent()) {
      final String explanation = unsafe.orElseThrow();
      execution.record(TicketHarnessRunner.failed(request, explanation));
      fail(execution, request, State.FAILED, explanation);
      return;
    }
    hooks.run(execution, TicketHook.BEGIN_CANCELLATION, entry, board, work);
    BoardTicketWorkflow.checkInterrupted();
    execute(execution, board, entry, prompt, request);
  }

  private static Optional<String> cleanupScope(BoardBranches branches, TicketMetadata ticket) {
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

  private void execute(TicketExecution execution, Path board, long entry, RenderedPrompt prompt,
      TicketPromptRequestDbo request) {
    final PromptReply reply;
    try {
      reply = runner.run(execution.board(), prompt, request, Access.REPOSITORY_CLEANUP, board,
          execution::record, execution::track);
    } catch (final InvalidPromptReplyException e) {
      fail(execution, request, State.INVALID_REPLY, e.getMessage());
      return;
    } catch (final AgentException e) {
      BoardTicketWorkflow.checkInterrupted();
      fail(execution, request, State.FAILED, "The cleanup harness could not finish.");
      log.warn("Ticket cleanup failed for {}", request.ticketId(), e);
      return;
    }
    finish(execution, board, entry, request, reply);
  }

  private void finish(TicketExecution execution, Path board, long entry,
      TicketPromptRequestDbo request, PromptReply reply) {
    if (reply instanceof PromptReply.Cancellation canceled) {
      hooks.run(execution, TicketHook.END_CANCELLATION, entry, board, PromptWork.empty());
      BoardTicketWorkflow.checkInterrupted();
      execution.owned(() -> {
        execution.store().cancellations().complete(request, canceled);
        return null;
      });
    } else if (reply instanceof PromptReply.Failure failure) {
      final String explanation = failure.progress().isBlank() ? failure.reason()
          : failure.reason() + "\n\n" + failure.progress();
      fail(execution, request, State.FAILED, explanation);
    }
  }

  private static void fail(TicketExecution execution, TicketPromptRequestDbo request, State state,
      String explanation) {
    execution.owned(() -> {
      execution.store().cancellations().fail(request, state, explanation);
      return null;
    });
  }
}
