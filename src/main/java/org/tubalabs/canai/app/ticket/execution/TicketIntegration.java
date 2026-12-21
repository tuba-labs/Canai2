package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardReadiness.Source;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ManualTestHookSuccesses;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Invocation;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Key;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.knowledge.KnowledgeBatch;
import org.tubalabs.canai.board.knowledge.KnowledgeConflict;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.persistence.MergeRetries;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.GitOperationException;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.integration.github.GitHubAppException;

@Component
@RequiredArgsConstructor
@Slf4j
class TicketIntegration {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final GitMerges git;
  private final TicketStepAttempts attempts;
  private final TicketStepHistory history;
  private final MergeVerification verification;
  private final TicketStageHooks hooks;
  private final ManualTestHookSuccesses successes;
  private final CanaiRuntimeDirectory runtime;
  private final TicketKnowledge knowledge;
  private final DependencyGate dependencies;
  private final TicketProgress progress;

  void run(TicketExecution execution, Path board) throws IOException {
    run(execution, board, Optional.empty());
  }

  void run(TicketExecution execution, Path board, Optional<MicroMerge> micro) throws IOException {
    // Only merges on the same board compete for the testing ref. Never hold a ticket lock here.
    synchronized (execution.store().merges()) {
      TicketExecution.checkInterrupted();
      final TicketDbo ticket = execution.owned(() -> {
        final TicketDbo current = execution.ticket();
        execution.store().timeLog().record(current, Phase.WORKING);
        return current;
      });
      final Key key = new Key(execution.board().id(), ticket.id());
      new MergeRetries(execution.store()).progress(ticket.metadata())
          .ifPresent(label -> progress.retrying(key, label));
      try {
        integrate(execution, board, ticket, micro);
      } finally {
        progress.endRetry(key);
      }
    }
  }

  private void integrate(TicketExecution execution, Path board, TicketDbo ticket,
      Optional<MicroMerge> micro) throws IOException {
    final BoardSettingsDbo config = settings.loadTicketDefaults(execution.board());
    final boolean revert = ticket.ticketSubState().orElseThrow()
        == TicketStatus.RUNNING.substate().REVERTING;
    final Path root = runtime.path().resolve("runs").resolve(execution.board().id())
        .resolve(ticket.id().value());
    final TicketMergePlan plan = new TicketMergePlan(execution, board, boards, git);
    final List<String> reverts;
    final MergeRefs refs;
    final Path workspace;
    try {
      synchronized (execution.store().dependencies()) {
        final DependencyGate.Snapshot snapshot =
            dependencies.snapshot(execution.board(), execution.store());
        if (!snapshot.check(ticket.metadata()).allowed()) {
          return;
        }
        refs = plan.prepare(config.branches(), ticket, snapshot.validatedTip().map(Source::commit));
      }
      if (micro.isPresent() && (!micro.orElseThrow().unchanged(plan, refs)
          || verification.forMerge(plan, refs).isEmpty())) {
        MicroMerge.queueAssessment(execution);
        return;
      }
      reverts = revert ? plan.reverts(ticket) : List.of();
      workspace = plan.workspace(root, refs, revert);
      if (revert) {
        git.openRevert(board, workspace, refs, reverts);
      } else {
        git.open(board, workspace, refs);
        if (micro.isPresent() && git.hasConflicts(workspace)) {
          MicroMerge.queueAssessment(execution);
          return;
        }
      }
    } catch (final GitCheckoutException | GitHubAppException e) {
      TicketExecution.checkInterrupted();
      log.warn("Cannot prepare integration for {}", ticket.id(), e);
      final Optional<TicketMergeDbo> checkpoint = execution.store().merges()
          .find(ticket.id(), TicketMergeDbo.key(ticket.id()));
      if (micro.isPresent()) {
        TicketStepOutcome.fail(execution, RepositoryStep.MERGE_PREPARATION_FAILED.diagnostic(
            micro.orElseThrow().diagnostics(checkpoint.flatMap(TicketMergeDbo::inputs)),
            e, Optional.empty()));
        return;
      }
      final PromptWork inputs = PromptWork.builder()
          .sourceRef(checkpoint.map(TicketMergeDbo::source))
          .targetRef(checkpoint.flatMap(TicketMergeDbo::inputs).map(MergeRefs::target)).build();
      final Invocation rejected = invocation(execution, ticket, config, revert, inputs, root);
      attempts.reject(execution, ticket, rejected, RepositoryStep.MERGE_PREPARATION_FAILED, e);
      return;
    }
    if (micro.isPresent()) {
      verifyAndPublish(plan, workspace, refs, reverts, List.of(),
          micro.orElseThrow().diagnostics(Optional.of(refs)));
      return;
    }
    final PromptWork context = PromptWork.builder().sourceRef(Optional.of(refs.source()))
        .targetRef(Optional.of(refs.target())).mergedCommits(reverts)
        .implementationVerification(revert || refs.tag().isPresent()
            ? Optional.empty() : verification.forMerge(plan, refs)).build();
    final Optional<Result> result = attempts.obtain(execution, ticket,
        invocation(execution, ticket, config, revert, context, workspace));
    if (result.isPresent()) {
      apply(plan, workspace, refs, reverts, result.orElseThrow());
    }
  }

  private Invocation invocation(TicketExecution execution, TicketDbo ticket,
      BoardSettingsDbo config, boolean revert, PromptWork work, Path directory) {
    final EngineChoice engine = config.suggestedMergeEngine()
        .orElse(ticket.suggestedImplementationEngine());
    final boolean resume = TicketStepHistory.hasAttempts(execution, ticket);
    final PromptType type = revert ? (resume ? PromptType.REVERT_RESUME : PromptType.REVERT)
        : resume ? PromptType.MERGE_RESUME : PromptType.MERGE;
    return new Invocation(type, work.toBuilder().progress(history.progress(execution, ticket))
        .build(), engine, directory, Access.WORKSPACE_WRITE);
  }

  private void apply(TicketMergePlan plan, Path workspace, MergeRefs refs, List<String> reverts,
      Result result) throws IOException {
    final TicketExecution execution = plan.execution();
    if (result.reply() instanceof PromptReply.Questions
        || result.reply() instanceof PromptReply.Failure) {
      TicketStepOutcome.park(execution, result);
      return;
    }
    if (!(result.reply() instanceof PromptReply.GitChange change)) {
      throw new IllegalStateException("Missing Git change evidence.");
    }
    verifyAndPublish(plan, workspace, refs, reverts, change.commits(), result.diagnostics());
  }

  private void verifyAndPublish(TicketMergePlan plan, Path workspace, MergeRefs refs,
      List<String> reverts, List<String> commits, AttemptDiagnostics diagnostics)
      throws IOException {
    final TicketExecution execution = plan.execution();
    final String head;
    final TicketDbo saved;
    try {
      head = plan.verify(workspace, refs, commits, reverts);
    } catch (final GitCheckoutException | GitHubAppException e) {
      TicketExecution.checkInterrupted();
      log.warn("Could not verify change for {}", execution.id(), e);
      TicketStepOutcome.fail(execution, RepositoryStep.VERIFICATION_FAILED
          .diagnostic(diagnostics, e, Optional.empty()));
      return;
    }
    TicketExecution.checkInterrupted();
    try {
      synchronized (execution.store().dependencies()) {
        if (!dependencies.allows(execution)) {
          return;
        }
        synchronized (execution.store().releases()) {
          final Optional<KnowledgeBatch> staged = reverts.isEmpty()
              ? knowledge.staged(execution, plan.checkpoint()) : Optional.empty();
          if (!publish(plan, refs, head, reverts, diagnostics)) {
            return;
          }
          saved = execution.owned(() -> finish(execution, reverts.isEmpty(), staged));
        }
      }
    } catch (final KnowledgeConflict conflict) {
      TicketStepOutcome.record(execution, diagnostics.knowledge().toBuilder()
          .resultRevision(Optional.of(head)).completed("Result verified and checkpointed.")
          .uncertainty("Knowledge publication incomplete. Check testing before retrying.").build(),
          conflict.getMessage(), Kind.VERIFICATION);
      return;
    } catch (final GitCheckoutException | GitHubAppException e) {
      TicketExecution.checkInterrupted();
      log.warn("Could not publish change for {}", execution.id(), e);
      TicketStepOutcome.fail(execution, RepositoryStep.PUBLICATION_FAILED
          .diagnostic(diagnostics, e, Optional.of(head)));
      return;
    }
    final TicketStageHooks.Outcome outcome = hooks.run(execution, TicketHook.BEGIN_MANUAL_TEST,
        saved.version(), workspace,
        PromptWork.builder().sourceRef(Optional.of(refs.source()))
            .targetRef(Optional.of(head)).mergedCommits(List.of(head)).build());
    if (outcome == TicketStageHooks.Outcome.SUCCEEDED && refs.tag().isEmpty()) {
      successes.record(execution.board(), refs.targetBranch(), head);
    }
  }

  private boolean publish(TicketMergePlan plan, MergeRefs refs, String head, List<String> reverts,
      AttemptDiagnostics diagnostics) throws IOException {
    final TicketExecution execution = plan.execution();
    try {
      plan.publish(settings.loadBranches(execution.board()), refs, head, reverts);
      return true;
    } catch (final GitOperationException e) {
      if (!reverts.isEmpty() || refs.tag().isPresent()
          || !e.confirmedTargetChange(refs.target(), head)) {
        throw e;
      }
      TicketExecution.checkInterrupted();
      if (diagnostics.stage() == TicketStatus.RUNNING.substate().MICRO_IMPLEMENTATION) {
        MicroMerge.queueAssessment(execution);
        return false;
      }
      new MergeRetries(execution.store()).targetChanged(execution.lease(),
          RepositoryStep.PUBLICATION_FAILED.diagnostic(diagnostics, e, Optional.of(head)));
      return false;
    }
  }

  private TicketDbo finish(TicketExecution execution, boolean testing,
      Optional<KnowledgeBatch> staged) throws IOException {
    final TicketDbo ticket = execution.ticket();
    if (testing) {
      return knowledge.beginManualTest(execution, ticket, staged);
    }
    return execution.store().tickets().saveTicket(ticket.toBuilder().status(TicketStatus.DONE)
        .ticketSubState(Optional.empty()).ready(false).build());
  }
}
