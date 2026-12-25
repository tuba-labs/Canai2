package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.deployment.TestDeployment;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ManualTestHookSuccesses;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.knowledge.KnowledgeBatch;
import org.tubalabs.canai.board.knowledge.KnowledgeConflict;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.MergeRetries;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitOperationException;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.integration.github.GitHubAppException;

@Component
@RequiredArgsConstructor
@Slf4j
class TicketPublication {
  private final BoardSettingsManager settings;
  private final TicketStageHooks hooks;
  private final ManualTestHookSuccesses successes;
  private final TicketKnowledge knowledge;
  private final DependencyGate dependencies;
  private final TestDeployment deployments;

  boolean reviewed(TicketMergePlan plan, MergeRefs refs, String head, boolean recovering)
      throws IOException {
    final TicketExecution execution = plan.execution();
    TicketExecution.checkInterrupted();
    synchronized (execution.store().dependencies()) {
      if (!dependencies.allows(execution)) {
        return false;
      }
      synchronized (execution.store().releases()) {
        final TicketMergeDbo saved = plan.checked(refs, head);
        if (recovering && published(plan, refs, head)) {
          return true;
        }
        try {
          plan.publish(settings.loadBranches(execution.board()), refs, head, List.of(), false);
          return true;
        } catch (final GitOperationException failure) {
          if (failure.confirmedTargetChange(refs.target(), head)) {
            // Keep the prior evidence in history. A fresh reply must cover the new inputs.
            execution.owned(() -> {
              if (!saved.equals(plan.checked(refs, head))) {
                throw GitFailure.CHECKPOINT_CHANGED.failure();
              }
              return execution.store().beginIntegration(execution.ticket().toBuilder()
                  .ready(true).build(), saved.toBuilder().verified(Optional.empty())
                  .inputs(Optional.empty()).build());
            });
            return false;
          }
          if (failure.failure() == GitFailure.PUBLICATION_UNCONFIRMED
              || failure.failure() == GitFailure.PUSH_FAILED
              || failure.failure() == GitFailure.TRACKING_UPDATE_FAILED) {
            if (published(plan, refs, head)) {
              return true;
            }
          }
          throw failure;
        }
      }
    }
  }

  private boolean published(TicketMergePlan plan, MergeRefs refs, String head) {
    final String tip = plan.git().fetch(plan.board(),
        plan.boards().remote(plan.execution().board()), refs.targetBranch());
    return head.equals(tip) || plan.git().includes(plan.board(), tip, head);
  }

  void complete(TicketMergePlan plan, Path workspace, MergeRefs refs, String head,
      List<String> reverts, AttemptDiagnostics attempt, boolean confirmOnly) throws IOException {
    final TicketExecution execution = plan.execution();
    final TicketDbo saved;
    TicketExecution.checkInterrupted();
    try {
      synchronized (execution.store().dependencies()) {
        if (!dependencies.allows(execution)) {
          return;
        }
        synchronized (execution.store().releases()) {
          final TicketMergeDbo checkpoint = plan.checked(refs, head);
          final Optional<KnowledgeBatch> staged = reverts.isEmpty()
              ? knowledge.staged(execution, checkpoint) : Optional.empty();
          if (!publish(plan, refs, head, reverts, attempt, confirmOnly)) {
            return;
          }
          saved = execution.owned(() -> {
            if (!checkpoint.equals(plan.checkpoint())) {
              throw GitFailure.CHECKPOINT_CHANGED_AFTER_PUSH.failure();
            }
            return finish(execution, reverts.isEmpty(), staged);
          });
        }
      }
    } catch (final KnowledgeConflict conflict) {
      TicketStepOutcome.record(execution, attempt.knowledge().toBuilder()
          .resultRevision(Optional.of(head)).completed("Result verified and checkpointed.")
          .uncertainty("Knowledge publication incomplete. Check testing before retrying.").build(),
          conflict.getMessage(), Kind.VERIFICATION);
      return;
    } catch (final GitCheckoutException | GitHubAppException e) {
      TicketExecution.checkInterrupted();
      log.warn("Could not confirm publication for {}", execution.id());
      TicketStepOutcome.fail(execution, RepositoryStep.PUBLICATION_FAILED
          .diagnostic(attempt, e, Optional.of(head)));
      return;
    }
    notifyTesting(execution, saved, workspace, refs, head);
  }

  void recorded(TicketExecution execution, Path workspace, TicketMergeDbo result)
      throws IOException {
    final Optional<KnowledgeBatch> staged = knowledge.staged(execution, result);
    final TicketDbo saved = execution.owned(() -> finish(execution, true, staged));
    if (result.verified().isPresent()) {
      notifyTesting(execution, saved, workspace, result.inputs().orElseThrow(),
          result.verified().orElseThrow());
    }
  }

  String testingBranch(TicketExecution execution) throws IOException {
    return TicketMergePlan.testingBranch(settings.loadBranches(execution.board()),
        execution.ticket());
  }

  private void notifyTesting(TicketExecution execution, TicketDbo saved, Path workspace,
      MergeRefs refs, String head) throws IOException {
    if (refs.tag().isEmpty()) {
      deployments.merged(execution.board(), refs.targetBranch(), head);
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
      AttemptDiagnostics attempt, boolean confirmOnly) throws IOException {
    final TicketExecution execution = plan.execution();
    try {
      plan.publish(settings.loadBranches(execution.board()), refs, head, reverts, confirmOnly);
      return true;
    } catch (final GitOperationException e) {
      if (!reverts.isEmpty() || refs.tag().isPresent()
          || !e.confirmedTargetChange(refs.target(), head)) {
        throw e;
      }
      TicketExecution.checkInterrupted();
      new MergeRetries(execution.store()).targetChanged(execution.lease(),
          RepositoryStep.PUBLICATION_FAILED.diagnostic(attempt, e, Optional.of(head)));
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
