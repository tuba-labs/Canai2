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
import org.tubalabs.canai.board.ticket.TicketBlocker;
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
        integrate(execution, board, ticket);
      } finally {
        progress.endRetry(key);
      }
    }
  }

  private void integrate(TicketExecution execution, Path board, TicketDbo ticket)
      throws IOException {
    if (execution.store().blocker(ticket.id())
        .filter(item -> item.kind() == TicketBlocker.Kind.AI_TESTS).isPresent()) {
      return;
    }
    final BoardSettingsDbo config = settings.loadTicketDefaults(execution.board());
    final EngineChoice engine = config.suggestedMergeEngine()
        .orElse(ticket.suggestedImplementationEngine());
    final boolean revert = ticket.ticketSubState().orElseThrow()
        == TicketStatus.RUNNING.substate().REVERTING;
    final boolean resume = TicketStepHistory.hasAttempts(execution, ticket);
    final PromptType type = revert ? (resume ? PromptType.REVERT_RESUME : PromptType.REVERT)
        : resume ? PromptType.MERGE_RESUME : PromptType.MERGE;
    final Path root = runtime.path().resolve("runs").resolve(execution.board().id())
        .resolve(ticket.id().value());
    final PromptWork work = PromptWork.builder().progress(history.progress(execution, ticket))
        .build();
    final TicketMergePlan plan = new TicketMergePlan(execution, board, boards, git);
    final Access access = Access.WORKSPACE_WRITE;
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
      reverts = revert ? plan.reverts(ticket) : List.of();
      workspace = plan.workspace(root, refs, revert);
      if (revert) {
        git.openRevert(board, workspace, refs, reverts);
      } else {
        git.open(board, workspace, refs);
      }
    } catch (final GitCheckoutException | GitHubAppException e) {
      TicketExecution.checkInterrupted();
      log.warn("Cannot prepare integration for {}", ticket.id(), e);
      final Optional<TicketMergeDbo> checkpoint = execution.store().merges()
          .find(ticket.id(), TicketMergeDbo.key(ticket.id()));
      final PromptWork inputs = work.toBuilder().sourceRef(checkpoint.map(TicketMergeDbo::source))
          .targetRef(checkpoint.flatMap(TicketMergeDbo::inputs).map(MergeRefs::target)).build();
      attempts.reject(execution, ticket, new Invocation(type, inputs, engine, root, access),
          RepositoryStep.MERGE_PREPARATION_FAILED, e);
      return;
    }
    final PromptWork context = work.toBuilder().sourceRef(Optional.of(refs.source()))
        .targetRef(Optional.of(refs.target())).mergedCommits(reverts)
        .implementationVerification(revert || refs.tag().isPresent()
            ? Optional.empty() : verification.forMerge(plan, refs)).build();
    final Optional<Result> result = attempts.obtain(execution, ticket,
        new Invocation(type, context, engine, workspace, access));
    if (result.isPresent()) {
      apply(plan, workspace, refs, reverts, result.orElseThrow());
    }
  }

  private void apply(TicketMergePlan plan, Path workspace, MergeRefs refs, List<String> reverts,
      Result result) throws IOException {
    final TicketExecution execution = plan.execution();
    if (result.reply() instanceof PromptReply.Questions
        || result.reply() instanceof PromptReply.Failure) {
      TicketStepOutcome.park(execution, result);
      return;
    }
    final String head;
    final TicketDbo saved;
    try {
      if (!(result.reply() instanceof PromptReply.GitChange change)) {
        throw new GitCheckoutException("Missing Git change evidence.");
      }
      head = plan.verify(workspace, refs, change.commits(), reverts);
    } catch (final GitCheckoutException | GitHubAppException e) {
      TicketExecution.checkInterrupted();
      log.warn("Could not verify change for {}", execution.id(), e);
      TicketStepOutcome.fail(execution, RepositoryStep.VERIFICATION_FAILED
          .diagnostic(result.diagnostics(), e, Optional.empty()));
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
          if (!publish(plan, refs, head, reverts, result)) {
            return;
          }
          saved = execution.owned(() -> {
            final PromptReply.GitChange change = (PromptReply.GitChange) result.reply();
            execution.store().aiTests().invalidate(execution.ticket().metadata(),
                change.invalidatedGoals(), head);
            return finish(execution, reverts.isEmpty(), staged);
          });
        }
      }
    } catch (final KnowledgeConflict conflict) {
      TicketStepOutcome.record(execution, result.diagnostics().knowledge().toBuilder()
          .resultRevision(Optional.of(head)).completed("Result verified and checkpointed.")
          .uncertainty("Knowledge publication incomplete. Check testing before retrying.").build(),
          conflict.getMessage(), Kind.VERIFICATION);
      return;
    } catch (final GitCheckoutException | GitHubAppException e) {
      TicketExecution.checkInterrupted();
      log.warn("Could not publish change for {}", execution.id(), e);
      TicketStepOutcome.fail(execution, RepositoryStep.PUBLICATION_FAILED
          .diagnostic(result.diagnostics(), e, Optional.of(head)));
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
      Result result) throws IOException {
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
      new MergeRetries(execution.store()).targetChanged(execution.lease(),
          RepositoryStep.PUBLICATION_FAILED.diagnostic(result.diagnostics(), e, Optional.of(head)));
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
