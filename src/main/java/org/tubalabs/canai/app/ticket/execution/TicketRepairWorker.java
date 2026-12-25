package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardReadiness.Source;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardProjectTrust;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketRepairs;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo.Operation;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo.State;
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
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Repair;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.tools.RepositoryFiles;

@Component
@RequiredArgsConstructor
@Slf4j
class TicketRepairWorker {
  private final BoardBaseService boards;
  private final BoardPromptManager prompts;
  private final TicketHarnessRunner runner;
  private final CanaiRuntimeDirectory runtime;
  private final GitTicketWorkspace git;
  private final GitMerges merges;
  private final DependencyGate dependencies;
  private final BuildRepair builds;
  private final BoardProjectTrust trust;

  boolean process(TicketExecution execution) {
    final TicketRepairs repairs = execution.store().repairs();
    final Optional<TicketRepairDbo> pending = repairs.pending(execution.id());
    if (pending.isEmpty()) {
      return false;
    }
    final TicketRepairDbo attempt = pending.get();
    try {
      if (attempt.state() != State.QUEUED) {
        throw new RepairStopped("Repair interrupted. No replay. Inspect the saved exchange "
            + "and workspace before requesting another attempt.");
      }
      run(execution, attempt);
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    } catch (final IOException | RuntimeException failure) {
      TicketExecution.checkInterrupted();
      repairs.pending(execution.id()).filter(current -> current.id().equals(attempt.id()))
          .ifPresent(current -> repairs.fail(execution.lease(), current, explain(failure)));
    }
    return true;
  }

  private void run(TicketExecution execution, TicketRepairDbo queued)
      throws IOException, InterruptedException {
    final TicketRepairs repairs = execution.store().repairs();
    final Source source = check(execution, queued);
    final RepairWorkspace workspace;
    try (final Span ignored = execution.timer().measure(Phase.WORKSPACE)) {
      workspace = RepairWorkspace.inspect(execution, queued, git,
          boards.sourceCheckoutDirectory(execution.board()), runtime, source);
    }
    final TicketDbo ticket = execution.ticket();
    final EngineChoice engine = workspace.failure().stage() == TicketStatus.RUNNING.substate()
        .DESIGNING ? ticket.suggestedDesignEngine() : ticket.suggestedImplementationEngine();
    final RenderedPrompt prompt;
    try (final Span ignored = execution.timer().measure(Phase.PROMPT)) {
      final PromptInput.Repair input = new RepairEvidence(execution.store(), queued)
          .input(ticket, source, workspace.exists());
      prompt = prompts.forBoard(execution.board()).render(PromptType.REPAIR,
          input);
    }
    if (!RepairEvidence.safe(prompt.text()).equals(prompt.text())) {
      throw new RepairStopped("Sensitive data detected. Review the repair prompt template.");
    }
    final TicketPromptRequestDbo request = repairs.start(execution.lease(), queued, prompt, engine);
    final TicketRepairDbo attempt = repairs.pending(ticket.id()).orElseThrow();
    final Optional<BuildRepair.Prepared> build = attempt.operation() == Operation.BUILD
        ? Optional.of(execution.owned(() -> {
          repairs.requireCurrent(execution.lease(), attempt);
          return builds.prepare(execution, workspace);
        })) : Optional.empty();
    final AttemptDiagnostics diagnostic = AttemptDiagnostics.forRequest(request,
        workspace.failure().stage(), PromptWork.empty());
    TicketExecution.checkInterrupted();
    final Repair plan = (Repair) runner.run(execution, prompt, request, Access.READ_ONLY,
        workspace.inspectionRoot(), diagnostic);
    if (plan.operation().equals("STOP")) {
      throw new RepairStopped(plan.summary() + " Review the blocker before retrying.");
    }
    if (!attempt.operation().name().equals(plan.operation())
        || build.isEmpty() && !plan.replacements().isEmpty()) {
      throw new RepairStopped("The proposed action was outside this repair's scope. "
          + "Review the failure and choose a manual next step.");
    }
    requireSource(execution, attempt, source);
    final String result;
    if (build.isPresent()) {
      builds.verify(execution, attempt, workspace, build.get(), plan.replacements());
      result = "Source edits applied. Build check passed against testing " + source.commit()
          + ". Git checks passed. Implementation requeued.";
    } else if (attempt.operation() == Operation.MERGE) {
      result = execution.owned(() -> repairMerge(execution, attempt, workspace));
    } else {
      final Checkout checkout = execution.owned(() -> {
        repairs.requireCurrent(execution.lease(), attempt);
        return workspace.reopen(attempt.operation());
      });
      result = "Git base restored. Verified branch, base and HEAD " + checkout.head()
          + ". Failed step requeued.";
    }
    synchronized (execution.store().dependencies()) {
      requireSource(execution, attempt, source);
      repairs.resume(execution.lease(), attempt, result + " " + plan.summary());
    }
  }

  private String repairMerge(TicketExecution execution, TicketRepairDbo attempt,
      RepairWorkspace workspace) throws IOException {
    execution.store().repairs().requireCurrent(execution.lease(), attempt);
    final TicketMergePlan plan = new TicketMergePlan(execution, workspace.board(), boards, merges);
    final MergeRefs refs = plan.checkpoint().inputs().orElseThrow();
    if (!refs.sourceBranch().equals(workspace.branch())
        || !refs.target().equals(workspace.source().commit())
        || workspace.source().branches().testingBranch().filter(refs.targetBranch()::equals)
            .isEmpty()) {
      throw new RepairStopped("Merge inputs changed. Choose Retry to prepare a new merge.");
    }
    final Path path = plan.workspace(workspace.directory().getParent(), refs, false);
    if (new RepositoryFiles(runtime.path()).occupied(path)) {
      throw new RepairStopped("Existing merge work preserved. Inspect it before choosing Retry.");
    }
    merges.repairCheckout(workspace.board(), path, refs);
    trust.inherit(workspace.board(), path);
    return "Merge checkout recreated. Verified source " + refs.source() + " and testing "
        + refs.target() + ". Merge requeued.";
  }

  private void requireSource(TicketExecution execution, TicketRepairDbo attempt, Source expected) {
    if (!check(execution, attempt).equals(expected)) {
      throw new RepairStopped("Testing or branch settings changed. Review before retrying.");
    }
  }

  private Source check(TicketExecution execution, TicketRepairDbo attempt) {
    TicketExecution.checkInterrupted();
    synchronized (execution.store().dependencies()) {
      execution.owned(() -> {
        execution.store().repairs().requireCurrent(execution.lease(), attempt);
        return null;
      });
      final DependencyGate.Snapshot snapshot =
          dependencies.snapshot(execution.board(), execution.store()).measuring(execution.timer());
      if (!snapshot.check(execution.ticket().metadata()).allowed()) {
        throw new RepairStopped("Prerequisites could not be verified. Review Depends on.");
      }
      return snapshot.source().orElseThrow(() -> new RepairStopped(
          "Testing unavailable. Check branch settings and repository access before retrying."));
    }
  }

  private static String explain(Exception error) {
    if (error instanceof RepairStopped || error instanceof BoardProjectTrust.WorkspaceFailure) {
      return error.getMessage();
    }
    if (error instanceof InvalidPromptReplyException || error instanceof AgentException) {
      return "No safe repair plan returned. Check the engine and saved exchange before retrying.";
    }
    if (error instanceof GitCheckoutException) {
      return "Git could not verify the ticket checkout or merge. Review the branch, base and "
          + "preserved changes before retrying.";
    }
    log.warn("Could not complete ticket repair", error);
    return "Repair incomplete. Check the current blocker, workspace and settings before retrying.";
  }
}
