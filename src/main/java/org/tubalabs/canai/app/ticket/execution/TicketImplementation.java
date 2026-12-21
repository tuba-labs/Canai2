package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Invocation;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.knowledge.KnowledgeConflict;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.report.ImplementationReport;
import org.tubalabs.canai.board.ticket.report.ReportScreenshot;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo.Verdict;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo;
import org.tubalabs.canai.board.ticket.work.ImplementationRevision;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.contract.GoalContract;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;

@Component
@RequiredArgsConstructor
@Slf4j
class TicketImplementation {
  private final TicketStepAttempts attempts;
  private final TicketStepHistory history;
  private final TicketStageHooks hooks;
  private final GitTicketWorkspace git;
  private final TicketKnowledge knowledge;
  private final DependencyGate dependencies;
  private final TicketRunFiles files;

  void run(TicketExecution execution, Path board, Checkout checkout) throws IOException {
    final TicketDbo ticket = execution.ticket();
    final long entry = TicketStepHistory.transition(execution).ticketVersion();
    final Path directory = checkout.directory();
    final Optional<UUID> rework = checkout.reworkTarget().flatMap(target -> execution.store()
        .merges().find(ticket.id(), TicketMergeDbo.key(ticket.id()))
        .flatMap(TicketMergeDbo::reworkExchange));
    final Optional<DependencyReviewDbo> review =
        execution.store().reviews().correction(ticket.id());
    final boolean resuming = review.isPresent() || rework.isPresent()
        || execution.store().aiTests().revisionRequest(ticket.id()).isPresent()
        || ticket.responseVersion() > 0 || TicketStepHistory.hasAttempts(execution, ticket);
    final PromptType type = resuming ? PromptType.IMPLEMENTATION_RESUME : PromptType.IMPLEMENTATION;
    final PromptWork context = PromptWork.builder().progress(history.progress(execution, ticket))
        .targetRef(checkout.reworkTarget())
        .reason(review.map(DependencyReviewDbo::correction)
            .or(() -> rework.flatMap(id ->
                execution.store().executionExplanation(ticket.id(), id))))
        .boardCheckout(Optional.of(execution.store().checkout().toString()))
        .sourceRef(Optional.of(checkout.head()))
        .build();
    hooks.run(execution, TicketHook.BEGIN_IMPLEMENTATION, entry, directory, context);
    TicketExecution.checkInterrupted();
    final Optional<Result> result =
        attempts.obtain(execution, ticket, invocation(ticket, type, context, directory));
    if (result.isPresent()) {
      apply(execution, board, checkout, entry, context, result.orElseThrow(), rework);
    }
  }

  private void apply(TicketExecution execution, Path board, Checkout checkout, long entry,
      PromptWork context, Result result, Optional<UUID> rework) throws IOException {
    if (!(result.reply() instanceof PromptReply.Implementation work)) {
      TicketStepOutcome.park(execution, result);
      return;
    }
    final List<ReportScreenshot> images;
    try {
      images = files.screenshots(execution.board(), result.request(),
          work.report().map(ImplementationReport::images).orElse(List.of()));
    } catch (final IOException e) {
      log.warn("Cannot import report images for {}", execution.id(), e);
      TicketStepAttempts.invalid(execution, result.diagnostics().reportImage(),
          "A screenshot is missing, unsafe or invalid. Check the report directory and retry.");
      return;
    }
    final Optional<UUID> staged;
    try {
      staged = knowledge.validate(execution, result.request().id(), work);
    } catch (final KnowledgeConflict conflict) {
      TicketStepAttempts.invalid(execution, result.diagnostics().knowledge(),
          conflict.getMessage());
      return;
    }
    final String source;
    try {
      synchronized (execution.store().dependencies()) {
        if (!dependencies.allows(execution)) {
          return;
        }
        execution.owned(() -> null);
        source = git.publish(board, checkout, "Implement ticket " + execution.id().value());
      }
      if (execution.store().tested(execution.id(), execution.ticket().responseVersion())
          .map(TicketMergeDbo::source).filter(source::equals).isPresent()) {
        throw GitFailure.NO_CORRECTION.mismatch(source, source);
      }
    } catch (final GitCheckoutException e) {
      if (Thread.currentThread().isInterrupted()) {
        throw e;
      }
      log.warn("Could not publish the implementation for {}", execution.id(), e);
      TicketStepOutcome.fail(execution, RepositoryStep.IMPLEMENTATION_FAILED
          .diagnostic(result.diagnostics(), e, Optional.empty()));
      return;
    }
    hooks.run(execution, TicketHook.END_IMPLEMENTATION, entry, checkout.directory(), context);
    TicketExecution.checkInterrupted();
    execution.owned(() -> {
      final UUID exchange = result.request().id();
      final ImplementationRevision revision = new ImplementationRevision(exchange, source);
      final List<AiTestDbo> tests = evidence(result, work, revision);
      final boolean failed = tests.stream().anyMatch(test -> test.verdict() == Verdict.FAILED);
      final TicketDbo next = execution.ticket().toBuilder().ready(!failed)
          .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build();
      final TicketMergeDbo merge = new TicketMergeDbo(next.id(), TicketMergeDbo.key(next.id()),
          source, Optional.empty(), Optional.empty()).toBuilder()
          .implementation(Optional.of(revision))
          .reworkExchange(rework).knowledgeExchange(staged)
          .reportExchange(work.report().map(report -> exchange)).build();
      return execution.store().beginIntegration(next, merge, images, tests);
    });
  }

  private static List<AiTestDbo> evidence(Result result, PromptReply.Implementation work,
      ImplementationRevision revision) {
    if (work.goalResults().isEmpty()) {
      return List.of();
    }
    final Map<UUID, String> goals = GoalContract.goals(result.request().message(),
        ReplyKind.IMPLEMENTATION);
    return work.goalResults().stream().map(item -> new AiTestDbo(result.request().ticketId(),
        UUID.randomUUID(), item.goalId(), goals.get(item.goalId()), revision,
        result.request().timestamp(), item.verdict(), item.evidence(), Optional.empty())).toList();
  }

  private static Invocation invocation(TicketDbo ticket, PromptType type, PromptWork work,
      Path directory) {
    return new Invocation(type, work, ticket.suggestedImplementationEngine(), directory,
        Access.WORKSPACE_WRITE);
  }
}
