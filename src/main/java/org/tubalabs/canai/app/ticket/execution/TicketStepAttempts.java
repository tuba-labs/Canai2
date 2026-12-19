package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.ticket.execution.TicketStepHistory.SavedReply;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@Component
@RequiredArgsConstructor
@Slf4j
class TicketStepAttempts {
  private final BoardPromptManager prompts;
  private final TicketHarnessRunner runner;

  Optional<Result> obtain(TicketExecution execution, TicketDbo ticket, Invocation invocation)
      throws IOException {
    final Optional<SavedReply> previous = TicketStepHistory.reusableReply(execution, ticket);
    if (previous.isPresent()) {
      final SavedReply saved = previous.orElseThrow();
      return validated(execution, saved.request(),
          () -> prompts.validateSaved(saved.request(), saved.message()));
    }
    final RenderedPrompt prompt = render(execution, invocation);
    final TicketPromptRequestDbo request = execution.owned(() -> execution.store()
        .startWork(ticket.id(), ticket.version(), invocation.engine(), prompt));
    return validated(execution, request, () -> runner.run(execution.board(), prompt, request,
        invocation.access(), invocation.workspace(), execution::record,
        execution::track));
  }

  void reject(TicketExecution execution, TicketDbo ticket, Invocation invocation,
      String reason) throws IOException {
    final RenderedPrompt prompt = render(execution, invocation);
    final TicketPromptRequestDbo request = execution.owned(() -> execution.store()
        .startWork(ticket.id(), ticket.version(), invocation.engine(), prompt));
    execution.record(TicketHarnessRunner.failed(request, reason));
  }

  private RenderedPrompt render(TicketExecution execution, Invocation invocation)
      throws IOException {
    return prompts.forBoard(execution.board()).render(invocation.type(),
        new PromptInput.Saved(execution.id(), invocation.work()));
  }

  private static Optional<Result> validated(TicketExecution execution,
      TicketPromptRequestDbo request, ReplyCall run) throws IOException {
    try {
      return Optional.of(new Result(request, run.get()));
    } catch (final InvalidPromptReplyException e) {
      invalid(execution, request, e.getMessage());
    } catch (final AgentException e) {
      if (Thread.currentThread().isInterrupted()) {
        throw e;
      }
      log.warn("Harness run {} failed for {}", request.id(), execution.id(), e);
    }
    return Optional.empty();
  }

  static void invalid(TicketExecution execution, TicketPromptRequestDbo request, String message) {
    execution.owned(() -> {
      execution.store().prompts().recordInvalidReply(new TicketInvalidReplyDbo(execution.id(),
          request.id(), execution.store().metadata(execution.id()).version(), message));
      return null;
    });
  }

  record Invocation(PromptType type, PromptWork work, EngineChoice engine, Path workspace,
                    Access access) {
  }

  record Result(TicketPromptRequestDbo request, PromptReply reply) {
  }

  @FunctionalInterface
  private interface ReplyCall {
    PromptReply get() throws IOException;
  }
}
