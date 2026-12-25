package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.knowledge.KnowledgeConflict;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.report.ReportScreenshot;
import org.tubalabs.canai.board.ticket.subtask.SubtaskProgressDbo;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo.Verdict;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo;
import org.tubalabs.canai.board.ticket.work.ImplementationRevision;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;

@Component
@RequiredArgsConstructor
class TicketImplementation {
  private final TicketWorkspace workspaces;
  private final TicketStepHistory history;
  private final TicketStageHooks hooks;
  private final TicketSource sources;
  private final TestingHandoff handoff;
  private final TicketKnowledge knowledge;
  private final TicketRunFiles files;

  void run(TicketExecution execution, Path board, Checkout checkout) throws IOException {
    final TicketDbo ticket = execution.ticket();
    final long entry = TicketStepHistory.transition(execution).ticketVersion();
    final Optional<TicketMergeDbo> saved = execution.store().merges()
        .find(ticket.id(), TicketMergeDbo.key(ticket.id()));
    // Older runs checkpointed the source before advancing to the merge step.
    if (saved.filter(merge -> merge.publicationIteration().isEmpty())
        .flatMap(TicketMergeDbo::implementation)
        .filter(revision -> TicketStepHistory.latest(execution, ticket)
            .filter(attempt -> attempt.request().id().equals(revision.exchange())).isPresent())
        .isPresent()) {
      execution.owned(() -> execution.store().tickets().saveTicket(ticket.toBuilder()
          .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING))
          .ready(true).build()));
      return;
    }
    final Optional<UUID> rework = checkout.reworkTarget()
        .flatMap(target -> saved.flatMap(TicketMergeDbo::reworkExchange));
    final Optional<DependencyReviewDbo> review =
        execution.store().reviews().correction(ticket.id());
    final boolean resuming = review.isPresent() || rework.isPresent()
        || execution.store().aiTests().revisionRequest(ticket.id()).isPresent()
        || ticket.responseVersion() > 0 || TicketStepHistory.hasAttempts(execution, ticket);
    final PromptType type = resuming ? PromptType.IMPLEMENTATION_RESUME : PromptType.IMPLEMENTATION;
    final PromptWork context = PromptWork.builder()
        .progress(SubtaskInstructions.progress(execution, ticket.type(),
            history.implementationProgress(execution, ticket)))
        .targetRef(checkout.reworkTarget())
        .reason(review.map(DependencyReviewDbo::correction)
            .or(() -> rework.flatMap(id ->
                execution.store().executionExplanation(ticket.id(), id))))
        .boardCheckout(Optional.of(execution.store().checkout().toString()))
        .sourceRef(Optional.of(checkout.head()))
        .build();
    final Optional<Result> result = workspaces.implement(execution, ticket, board, checkout, entry,
        type, context);
    if (result.isPresent()) {
      apply(execution, board, checkout, entry, context, result.orElseThrow(), rework);
    }
  }

  private void apply(TicketExecution execution, Path board, Checkout checkout, long entry,
      PromptWork context, Result result, Optional<UUID> rework) throws IOException {
    if (result.reply() instanceof PromptReply.Sequential batch) {
      try {
        if (execution.ticket().type() != TicketType.SEQUENTIAL
            || !workspaces.checkpoint(execution, board, checkout, result, batch)) {
          final String message = "Check the item, sequence, intermediate actions, edits "
              + "and image references.";
          TicketStepOutcome.record(execution, result.diagnostics().agent(
              new PromptReply.Failure("failed", message, batch.evidence())), message,
              TicketWorkFailureDbo.Kind.AGENT);
        } else if (execution.store().subtasks().progress(execution.id()).failure().isPresent()) {
          canIntegrate(execution, result);
        } else {
          queue(execution);
        }
      } catch (final GitCheckoutException e) {
        TicketStepOutcome.fail(execution, RepositoryStep.CHECKOUT_FAILED.diagnostic(
            result.diagnostics(), e, Optional.empty()));
      }
      return;
    }
    if (execution.ticket().type() == TicketType.SEQUENTIAL && !canIntegrate(execution, result)) {
      return;
    }
    if (!(result.reply() instanceof PromptReply.Implementation work)) {
      TicketStepOutcome.park(execution, result);
      return;
    }
    final Optional<List<ReportScreenshot>> imported = files.screenshots(execution, result,
        work.screenshots());
    if (imported.isEmpty()) {
      return;
    }
    final List<ReportScreenshot> images = imported.orElseThrow();
    final Optional<UUID> staged;
    try {
      staged = knowledge.validate(execution, result.request().id(), work);
    } catch (final KnowledgeConflict conflict) {
      TicketStepAttempts.invalid(execution, result.diagnostics().knowledge(),
          conflict.getMessage());
      return;
    }
    if (work.outcome().equals("no_changes")
        || work.source().isPresent() && work.testingCommit().isPresent()) {
      handoff.recorded(execution, checkout, result, work.source(), work.target(),
          work.testingCommit(), staged, images);
      return;
    }
    if (work.source().isPresent() && result.request().usesTestingTools()) {
      handoff.review(execution, board, checkout, result, work, staged, images);
      return;
    }
    if (work.testingCommit().isPresent()) {
      handoff.complete(execution, board, checkout, result, work.testingCommit().orElseThrow(),
          staged, images);
      return;
    }
    // Failed goals and historical replies have no publication receipt. Never replace an
    // uncertain publication with a checkpoint eligible for cancellation or another merge.
    final Optional<String> attempted = TestingSession.active(execution)
        .flatMap(TicketMergeDbo::verified);
    if (attempted.isPresent()) {
      TicketStepOutcome.fail(execution, RepositoryStep.PUBLICATION_FAILED.diagnostic(
          result.diagnostics(), GitFailure.PRIOR_PUBLICATION_UNCONFIRMED.failure(), attempted));
      return;
    }
    final Optional<String> source = sources.publish(execution, board, checkout, result);
    if (source.isEmpty()) {
      return;
    }
    hooks.run(execution, TicketHook.END_IMPLEMENTATION, entry, checkout.directory(), context);
    TicketExecution.checkInterrupted();
    execution.owned(() -> {
      final UUID exchange = result.request().id();
      final TicketMergeDbo checkpoint = TicketSource.checkpoint(result, source.orElseThrow());
      final ImplementationRevision revision = checkpoint.implementation().orElseThrow();
      final List<AiTestDbo> tests = ImplementationEvidence.from(result, revision);
      final boolean failed = tests.stream().anyMatch(test -> test.verdict() == Verdict.FAILED);
      final TicketDbo next = execution.ticket().toBuilder().ready(!failed)
          .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build();
      final TicketMergeDbo merge = checkpoint.toBuilder()
          .reworkExchange(rework).knowledgeExchange(staged)
          .reportExchange(work.report().map(report -> exchange)).build();
      return execution.store().beginIntegration(next, merge, images, tests);
    });
  }

  private void queue(TicketExecution execution) {
    execution.owned(() -> execution.store().tickets().saveTicket(
        execution.ticket().toBuilder().ready(true).build()));
  }

  private boolean canIntegrate(TicketExecution execution, Result result) {
    final SubtaskProgressDbo state = execution.store().subtasks().progress(execution.id());
    if (state.finished() && state.pending().isEmpty()) {
      return true;
    }
    if (result.reply() instanceof PromptReply.Failure failure
        && state.failure().isEmpty() && state.pending().isEmpty() && state.batchStart().isEmpty()
        && state.lastExchange().filter(result.request().id()::equals).isPresent()
        && failure.reason().equals("SUBTASK_BATCH")) {
      queue(execution);
    } else if (state.failure().isPresent()
        || result.reply() instanceof PromptReply.Implementation) {
      final String reason = state.failure().isPresent()
          ? execution.store().subtasks().history(execution.id(), state.item()).getLast().evidence()
          : "Complete the ordered list before verification.";
      TicketStepOutcome.record(execution, result.diagnostics().agent(
          new PromptReply.Failure("failed", reason, state.label())), reason,
          TicketWorkFailureDbo.Kind.AGENT);
    } else {
      TicketStepOutcome.park(execution, result);
    }
    return false;
  }
}
