package org.tubalabs.canai.app;

import java.io.IOException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.prompts.FilePromptRequests;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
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
    final Optional<TicketPromptExchange> previous = latest(execution, ticket, true);
    if (execution.store().currentRetry(ticket.id()).isEmpty() && previous
        .flatMap(TicketPromptExchange::response)
        .filter(TicketPromptExchange.Response::successfullyCalled).isPresent()) {
      final TicketPromptExchange saved = previous.orElseThrow();
      final TicketPromptRequestDbo request = execution.store().prompts()
          .find(ticket.id(), saved.request().id()).orElseThrow();
      final String response = execution.store().promptResponses().find(ticket.id(), request.id())
          .orElseThrow().message();
      return validated(execution, request, () -> prompts.validateSaved(request.type(), response));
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
      execution.owned(() -> {
        execution.store().prompts().recordInvalidReply(new TicketInvalidReplyDbo(execution.id(),
            request.id(), execution.store().metadata(execution.id()).version(), e.getMessage()));
        return null;
      });
    } catch (final AgentException e) {
      if (Thread.currentThread().isInterrupted()) {
        throw e;
      }
      log.warn("Harness run {} failed for {}", request.id(), execution.id(), e);
    }
    return Optional.empty();
  }

  static Optional<TicketPromptExchange> latest(TicketExecution execution, TicketDbo ticket,
      boolean afterAnswers) {
    return attempts(execution, ticket, afterAnswers).findFirst();
  }

  private static Stream<TicketPromptExchange> attempts(TicketExecution execution, TicketDbo ticket,
      boolean afterAnswers) {
    final TicketSubState step = ticket.ticketSubState().orElseThrow();
    final OffsetDateTime entered = transition(execution).entered();
    final OffsetDateTime cutoff = afterAnswers ? execution.store().input().history(ticket.id())
        .stream().filter(round -> round.step().equals(ticket.ticketSubState()))
        .flatMap(round -> round.resumedAt().stream()).max(OffsetDateTime::compareTo)
        .filter(instant -> instant.isAfter(entered)).orElse(entered) : entered;
    return execution.store().prompts().history(ticket.id()).reversed().stream()
        .filter(exchange -> !exchange.request().timestamp().isBefore(cutoff)
            && FilePromptRequests.matchesStep(exchange.request().type(), step));
  }

  static TicketTransitionDbo transition(TicketExecution execution) {
    final List<TicketTransitionDbo> transitions =
        execution.store().history().transitions(execution.id());
    if (!transitions.isEmpty()) {
      return transitions.getLast();
    }
    final TicketDbo ticket = execution.ticket();
    return new TicketTransitionDbo(ticket.id(), execution.lease().token(), ticket.version(),
        ticket.created(), ticket.status(), ticket.ticketSubState(), Optional.empty());
  }

  Optional<String> progress(TicketExecution execution, TicketDbo ticket) {
    return attempts(execution, ticket, false)
        .filter(exchange -> exchange.response().filter(
            TicketPromptExchange.Response::successfullyCalled).isPresent())
        .flatMap(exchange -> execution.store().promptResponses()
            .find(ticket.id(), exchange.request().id())
            .flatMap(response -> progress(prompts, exchange.request().type(), response.message()))
            .stream()).filter(value -> !value.isBlank()).findFirst();
  }

  static void park(TicketExecution execution, Result result) {
    switch (result.reply()) {
      case PromptReply.Questions questions -> execution.owned(() -> execution.store().input()
          .request(execution.id(), execution.ticket().version(), questions.questions()));
      case PromptReply.Failure failure -> fail(execution, result, failure.reason()
          + (failure.progress().isBlank() ? "" : "\n\n" + failure.progress()));
      default -> throw new IllegalStateException("Unexpected reply for the ticket work step.");
    }
  }

  static void fail(TicketExecution execution, Result result, String explanation) {
    execution.owned(() -> {
      execution.store().recordWorkFailure(new TicketWorkFailureDbo(execution.id(),
          result.request().id(), explanation));
      return null;
    });
  }

  private static Optional<String> progress(BoardPromptManager prompts, PromptType type, String text) {
    try {
      return switch (prompts.validateSaved(type, text)) {
        case PromptReply.Questions questions -> Optional.of(questions.progress());
        case PromptReply.Failure failure -> Optional.of(failure.progress());
        default -> Optional.empty();
      };
    } catch (final InvalidPromptReplyException e) {
      return Optional.empty();
    }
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
