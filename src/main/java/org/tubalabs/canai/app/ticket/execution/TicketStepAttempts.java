package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.ticket.execution.TicketStepHistory.SavedReply;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketRetryDbo;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo.AgentRun;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer.Span;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.git.GitCheckoutException;

@Component
@RequiredArgsConstructor
@Slf4j
class TicketStepAttempts {
  private final BoardPromptManager prompts;
  private final TicketClassification classification;
  private final TicketHarnessRunner runner;

  Optional<Result> recover(TicketExecution execution) throws IOException {
    final AgentRun run = execution.lease().agent().orElseThrow();
    final TicketDbo ticket = execution.ticket();
    if (ticket.version() != run.version()) {
      throw new IllegalStateException("Ticket changed during the agent invocation.");
    }
    final TicketPromptRequestDbo request = execution.store().prompts()
        .find(ticket.id(), run.exchange()).orElseThrow();
    final AttemptDiagnostics attempt = new AttemptDiagnostics(ticket.id(), run.exchange(),
        ticket.ticketSubState().orElseThrow(), run.source(), run.target());
    final TicketAgentTurn turn = TicketAgentTurn.managed(execution, request, attempt).orElseThrow();
    final Optional<TicketPromptResponseDbo> saved = execution.store().promptResponses()
        .find(ticket.id(), run.exchange());
    if (saved.isPresent()) {
      turn.recorded();
      return saved.get().successfullyCalled() ? validated(execution, request, attempt,
          () -> prompts.validateSaved(request, saved.get().message())) : Optional.empty();
    }
    // Attachment bypasses workspace preparation and opening a provider conversation.
    return validated(execution, request, attempt, () -> runner.run(execution,
        prompts.restore(request), request, request.type().access(), execution.store().checkout(),
        attempt));
  }

  Optional<Result> obtain(TicketExecution execution, TicketDbo ticket, Invocation invocation)
      throws IOException {
    return obtain(execution, ticket, invocation, () -> render(execution, invocation));
  }

  Optional<Result> obtain(TicketExecution execution, TicketDbo ticket, Invocation invocation,
      IoSupplier<RenderedPrompt> renderer) throws IOException {
    return obtain(execution, ticket, invocation, renderer, ignored -> false);
  }

  Optional<Result> obtain(TicketExecution execution, TicketDbo ticket, Invocation invocation,
      IoSupplier<RenderedPrompt> renderer, Predicate<UUID> consumed)
      throws IOException {
    final Optional<Result> recovered = execution.recovered()
        .filter(result -> !consumed.test(result.request().id())).filter(result ->
        ticket.ticketSubState().filter(result.diagnostics().stage()::equals).isPresent());
    if (recovered.isPresent()) {
      return recovered;
    }
    final Optional<SavedReply> previous = invocation.type().maintenance() || invocation.type().yolo()
        ? Optional.empty() : TicketStepHistory.reusableReply(execution, ticket)
            .filter(saved -> !consumed.test(saved.request().id()));
    final TicketSubState stage = ticket.ticketSubState().orElseThrow();
    if (previous.isPresent()) {
      execution.preparation().reusedReply();
      final SavedReply saved = previous.orElseThrow();
      return validated(execution, saved.request(),
          AttemptDiagnostics.forRequest(saved.request(), stage, invocation.work()),
          () -> saved.request().correctionOf().map(original -> prompts.restore(saved.request())
              .contract().validateCorrection(execution.store().promptResponses()
                  .find(execution.id(), original).orElseThrow().message(), saved.message()))
              .orElseGet(() -> prompts.validateSaved(saved.request(), saved.message())));
    }
    if (invocation.type() == PromptType.DESIGN || invocation.type() == PromptType.IMPLEMENTATION
        || invocation.type() == PromptType.IMPLEMENTATION_RESUME) {
      final PreparationTimer timer = execution.timer().classification();
      final TicketExecution classifier = execution.withPreparation(new TicketPreparation(timer));
      try (final Span ignored = execution.timer().measure(Phase.CLASSIFICATION)) {
        classification.consider(classifier, ticket, invocation.type() != PromptType.DESIGN);
      } finally {
        execution.timer().classified(timer);
      }
      TicketExecution.checkInterrupted();
    }
    final RenderedPrompt prompt;
    try (final Span ignored = execution.timer().measure(Phase.PROMPT)) {
      prompt = renderer.get();
    }
    try {
      invocation.beforeStart().run();
    } catch (final GitCheckoutException e) {
      if (Thread.currentThread().isInterrupted()) {
        throw e;
      }
      log.warn("Could not verify the implementation checkout for {}", ticket.id(), e);
      reject(execution, ticket, invocation, prompt,
          attempt -> RepositoryStep.CHECKOUT_FAILED.diagnostic(attempt, e, Optional.empty()));
      return Optional.empty();
    }
    final TicketPromptRequestDbo request = start(execution, ticket, invocation, prompt);
    final AttemptDiagnostics attempt = AttemptDiagnostics.forRequest(request, stage,
        invocation.work());
    return validated(execution, request, attempt, () -> runner.run(execution, prompt, request,
        invocation.type().access(), invocation.workspace(), attempt));
  }

  void reject(TicketExecution execution, TicketDbo ticket, Invocation invocation,
      RepositoryStep step, RuntimeException cause) throws IOException {
    reject(execution, ticket, invocation, attempt ->
        step.diagnostic(attempt, cause, Optional.empty()));
  }

  void reject(TicketExecution execution, TicketDbo ticket, Invocation invocation,
      Function<AttemptDiagnostics, TicketDiagnosticDbo> failure) throws IOException {
    final RenderedPrompt prompt;
    try (final Span ignored = execution.timer().measure(Phase.PROMPT)) {
      prompt = render(execution, invocation);
    }
    reject(execution, ticket, invocation, prompt, failure);
  }

  private static TicketPromptRequestDbo start(TicketExecution execution, TicketDbo ticket,
      Invocation invocation, RenderedPrompt prompt) {
    try (final Span ignored = execution.timer().measure(Phase.PROMPT)) {
      return execution.owned(() -> execution.store()
          .startWork(ticket.id(), ticket.version(), invocation.engine(), prompt));
    }
  }

  private static void reject(TicketExecution execution, TicketDbo ticket, Invocation invocation,
      RenderedPrompt prompt, Function<AttemptDiagnostics, TicketDiagnosticDbo> failure) {
    final TicketPromptRequestDbo request = start(execution, ticket, invocation, prompt);
    final AttemptDiagnostics attempt = AttemptDiagnostics.forRequest(request,
        ticket.ticketSubState().orElseThrow(), invocation.work());
    execution.preparation().record(execution, request, Optional.empty());
    final TicketDiagnosticDbo diagnostic = failure.apply(attempt);
    execution.record(TicketHarnessRunner.failed(request, diagnostic.observed()),
        Optional.of(diagnostic));
  }

  private RenderedPrompt render(TicketExecution execution, Invocation invocation)
      throws IOException {
    final RenderedPrompt rendered = prompts.forBoard(execution.board()).render(invocation.type(),
        new PromptInput.Saved(execution.id(), invocation.work()));
    if (invocation.type().integratesTesting()) {
      return execution.store().currentRetry(execution.id())
          .flatMap(TicketRetryDbo::implementationInstructions)
          .map(instructions -> rendered.withText(rendered.text()
              + "\n\n## User instructions for this implementation retry\n"
              + "Check earlier work against this request. If it was already published, "
              + "implement and publish only the remaining changes.\n\n" + instructions))
          .orElse(rendered);
    }
    if (!invocation.type().maintenance() && !invocation.type().yolo()) {
      return rendered;
    }
    final String text = invocation.type().yolo()
        ? EvidenceText.withoutCredentials(rendered.text()) : RepairEvidence.safe(rendered.text());
    return rendered.withText(text);
  }

  private Optional<Result> validated(TicketExecution execution,
      TicketPromptRequestDbo request, AttemptDiagnostics attempt, ReplyCall run)
      throws IOException {
    try {
      final PromptReply reply = run.get();
      final boolean unavailable = request.usesTestingTools()
          && reply instanceof PromptReply.Failure failure && failure.outcome().equals("failed")
          && runner.testingUnavailable(execution.board(), request);
      return Optional.of(new Result(request, reply, attempt, unavailable));
    } catch (final InvalidPromptReplyException e) {
      final TicketDiagnosticDbo diagnostic = attempt.invalid(e.violation());
      final String reason = diagnostic.contract().orElseThrow() + " reply. "
          + diagnostic.observed() + " Expected " + diagnostic.expected();
      if (request.correctable() && request.correctionOf().isEmpty()
          && runner.supportsCorrection(request)) {
        return correct(execution, new TicketInvalidReplyDbo(execution.id(), request.id(),
            execution.ticket().version(), reason), diagnostic, Optional.empty());
      }
      invalid(execution, diagnostic, reason);
    } catch (final AgentException e) {
      if (Thread.currentThread().isInterrupted()) {
        throw e;
      }
      if (execution.store().pausedExchange(execution.id())
          .filter(request.id()::equals).isPresent()) {
        return Optional.empty();
      }
      if (request.type().yolo()) {
        log.warn("Private YOLO run {} failed for {}", request.id(), execution.id());
      } else {
        log.warn("Harness run {} failed for {}", request.id(), execution.id(), e);
      }
    }
    return Optional.empty();
  }

  Optional<Result> guided(TicketExecution execution, TicketRetryDbo retry) throws IOException {
    final TicketInvalidReplyDbo failure = execution.store().prompts()
        .currentInvalidReply(execution.id()).orElseThrow();
    final TicketDiagnosticDbo diagnostic = execution.store().prompts()
        .diagnostic(execution.id(), retry.id()).orElseGet(() ->
            HarnessFailure.RUN.diagnostic(new AttemptDiagnostics(execution.id(), retry.id(),
                execution.ticket().ticketSubState().orElseThrow(), Optional.empty(),
                Optional.empty())));
    return correct(execution, failure, diagnostic, retry.guidance());
  }

  private Optional<Result> correct(TicketExecution execution, TicketInvalidReplyDbo failure,
      TicketDiagnosticDbo diagnostic, Optional<String> guidance) throws IOException {
    final ReplyCorrection correction = new ReplyCorrection(execution, failure);
    final TicketPromptRequestDbo original = correction.original();
    final RenderedPrompt saved = prompts.restore(original);
    final String message = correction.prompt(original.id(), saved.contract(), guidance,
        prompts.forBoard(execution.board()).fragments().lines(PromptType.REPLY_CORRECTION));
    final TicketPromptRequestDbo request = execution.owned(() ->
        execution.store().startCorrection(failure,
            guidance.isEmpty() ? Optional.of(diagnostic) : Optional.empty(), message));
    final AttemptDiagnostics attempt = new AttemptDiagnostics(execution.id(), request.id(),
        diagnostic.stage(), diagnostic.sourceRevision(), diagnostic.targetRevision());
    return validated(execution, request, attempt, () ->
        saved.contract().validateCorrection(execution.store().promptResponses()
            .find(execution.id(), original.id()).orElseThrow().message(),
            runner.correct(execution, request, attempt)));
  }

  static void invalid(TicketExecution execution, TicketDiagnosticDbo diagnostic, String message) {
    execution.owned(() -> {
      execution.store().prompts().recordInvalidReply(new TicketInvalidReplyDbo(execution.id(),
          diagnostic.id(), execution.store().metadata(execution.id()).version(), message),
          Optional.of(diagnostic));
      return null;
    });
  }

  record Invocation(PromptType type, PromptWork work, EngineChoice engine, Path workspace,
                    Runnable beforeStart) {
    Invocation(PromptType type, PromptWork work, EngineChoice engine, Path workspace) {
      this(type, work, engine, workspace, () -> {});
    }
  }

  record Result(TicketPromptRequestDbo request, PromptReply reply, AttemptDiagnostics diagnostics,
                boolean testingUnavailable) {
  }

  @FunctionalInterface
  private interface ReplyCall {
    PromptReply get() throws IOException;
  }
}
