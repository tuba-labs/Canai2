package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.maintenance.MaintenanceOperation;
import org.tubalabs.canai.app.maintenance.MaintenanceOperations;
import org.tubalabs.canai.app.ticket.execution.MaintenanceApproval.Permit;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Invocation;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.ticket.Maintenance.Scope;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;
import org.tubalabs.canai.board.ticket.work.MaintenanceEventDbo;
import org.tubalabs.canai.board.ticket.work.MaintenanceEventDbo.Phase;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.MaintenanceExecution;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.MaintenancePlan;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.MaintenanceVerification;

@Component
@RequiredArgsConstructor
@Slf4j
class TicketMaintenance {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();

  private final TicketStepAttempts attempts;
  private final MaintenanceOperations operations;
  private final MaintenanceApproval approvals;

  void run(TicketExecution execution, Path source, TicketDbo ticket) throws IOException {
    final TicketSubState step = ticket.ticketSubState().orElseThrow();
    if (step == STEPS.MAINTENANCE_PLAN) {
      plan(execution, source, ticket);
    } else if (step == STEPS.MAINTENANCE_EXECUTE) {
      execute(execution, source, ticket);
    } else if (step == STEPS.MAINTENANCE_VERIFY) {
      verify(execution, source, ticket);
    }
  }

  private void plan(TicketExecution execution, Path source, TicketDbo ticket) throws IOException {
    final Optional<MaintenanceOperation> target = inspect(source, ticket);
    final String reason = target.map(MaintenanceOperation::describe)
        .orElse("No eligible target. Report failure. Check the scope, path and permissions.");
    final Optional<Result> answer = ask(execution, source, ticket, PromptType.MAINTENANCE_PLAN,
        reason + latest(execution).map(event -> "\nPrevious result " + event.detail()).orElse(""));
    if (answer.isEmpty()) {
      return;
    }
    final Result result = answer.orElseThrow();
    if (!(result.reply() instanceof MaintenancePlan plan)) {
      TicketStepOutcome.park(execution, result);
    } else if (target.filter(value -> value.name().equals(plan.operation())).isPresent()) {
      final String review = target.orElseThrow().review(plan);
      execution.owned(() -> execution.store().input().reviewMaintenance(ticket.id(),
          execution.ticket().version(), review, result.request().id(), target.orElseThrow().scope()));
    } else {
      final String message = "Unsupported operation or unavailable target. Check scope and path.";
      TicketStepOutcome.record(execution, result.diagnostics().agent(
          new PromptReply.Failure("failed", message, "")), message, Kind.AGENT);
    }
  }

  private Optional<MaintenanceOperation> inspect(Path source, TicketDbo ticket) {
    try {
      return Optional.of(operations.plan(source, ticket));
    } catch (final IOException | IllegalArgumentException unavailable) {
      return Optional.empty();
    }
  }

  private void execute(TicketExecution execution, Path source, TicketDbo ticket) throws IOException {
    try {
      final Permit permit = execution.owned(() -> {
        if (requiresInstallationPermit(ticket)) {
          return pending(execution, ticket, source);
        }
        return approvals.consume(execution.store(), ticket, source).orElseThrow(() ->
            new ApprovalUnavailable("Missing, expired or consumed maintenance approval. "
                + "Inspect the previous result before retrying. No operation repeated."));
      });
      confirm(execution, source, ticket, permit);
    } catch (final ApprovalUnavailable unavailable) {
      TicketExecution.checkInterrupted();
      replan(execution, latest(execution).map(MaintenanceEventDbo::planId)
          .orElseGet(UUID::randomUUID), unavailable.getMessage());
    }
  }

  private void confirm(TicketExecution execution, Path source, TicketDbo ticket, Permit permit)
      throws IOException {
    final Optional<Result> answer = ask(execution, source, ticket, PromptType.MAINTENANCE_EXECUTE,
        "planId " + permit.plan() + "\n" + permit.question().question());
    if (answer.isEmpty()) {
      return;
    }
    final Result result = answer.orElseThrow();
    if (!(result.reply() instanceof MaintenanceExecution confirmation)) {
      TicketStepOutcome.park(execution, result);
      return;
    }
    if (!permit.plan().toString().equals(confirmation.planId())) {
      replan(execution, permit.plan(), "Plan confirmation mismatch. Nothing executed.");
      return;
    }
    execution.owned(() -> {
      final TicketDbo current = execution.ticket();
      final boolean installation = requiresInstallationPermit(current);
      final long version = installation && !ticket.ready()
          ? ticket.version() : ticket.version() + 1;
      if (!current.equals(ticket.toBuilder().ready(false).version(version).build())) {
        throw new ApprovalUnavailable("Ticket changed during confirmation. Nothing executed.");
      }
      if (installation) {
        if (!pending(execution, current, source).equals(permit)) {
          throw new ApprovalUnavailable("Local approval changed. Installation did not start.");
        }
      } else if (!approvals.valid(execution.store(), permit)) {
        throw new ApprovalUnavailable("Approval changed. Nothing executed.");
      }
      TicketExecution.checkInterrupted();
      apply(execution, source, current, permit, installation, ticket.version());
      return null;
    });
  }

  private static boolean requiresInstallationPermit(TicketDbo ticket) {
    final Scope scope = ticket.maintenance().orElseThrow().scope();
    return scope == Scope.CODEBASE_MEMORY || scope == Scope.BLENDER;
  }

  private Permit pending(TicketExecution execution, TicketDbo ticket, Path source) {
    final MaintenanceEventDbo event = latest(execution).orElseThrow(() ->
        new ApprovalUnavailable("Missing approval history. No installation attempted."));
    if (event.phase() == Phase.STARTED || event.phase() == Phase.APPLIED) {
      throw new ApprovalUnavailable("Installation already started. Approval spent. "
          + "Inspect the interrupted attempt and target before retrying. No operation repeated.");
    }
    if (event.phase() != Phase.APPROVED) {
      throw new ApprovalUnavailable("No current approval. No installation attempted.");
    }
    try {
      return approvals.pendingInstallation(execution.store(), ticket, source, event);
    } catch (final ApprovalUnavailable unavailable) {
      throw new ApprovalUnavailable(unavailable.getMessage() + " Installation did not start.",
          unavailable);
    }
  }

  private void apply(TicketExecution execution, Path source, TicketDbo current, Permit permit,
      boolean installation, long initialVersion) {
    final String recovery = installation && initialVersion > permit.queued().version()
        ? "Resumed read-only confirmation with the original approval. " : "";
    // Commit the start before retiring the local receipt. Recovery must see it even on a crash.
    final TicketDbo started = execution.store().advanceMaintenance(current,
        permit.plan(), Phase.STARTED, recovery + "Attempt started. If interrupted, "
            + "inspect this target before any further action.\n" + permit.operation().describe());
    if (installation && new MaintenancePermits(execution.store()).consume(source, permit.queued())
        .filter(permit::equals).isEmpty()) {
      replan(execution, permit.plan(), "Could not claim local approval at start. "
          + "Installer was not invoked. Check prior attempts before retrying.");
      return;
    }
    try {
      final String evidence = operations.execute(source, current.maintenance().orElseThrow(),
          permit.operation());
      execution.store().advanceMaintenance(started.toBuilder().ready(true)
          .ticketSubState(Optional.of(STEPS.MAINTENANCE_VERIFY)).build(),
          permit.plan(), Phase.APPLIED, evidence);
    } catch (final IOException | IllegalArgumentException failure) {
      final String reason = installation ? "Installation started but failed or was interrupted. "
          : "Stopped. Target changed or operation failed. ";
      replan(execution, permit.plan(), reason
          + "Partial results possible. Inspect before approving a new attempt.\n"
          + permit.operation().observation());
    }
  }

  private void verify(TicketExecution execution, Path source, TicketDbo ticket) throws IOException {
    final Optional<MaintenanceEventDbo> applied = latest(execution)
        .filter(event -> event.phase() == Phase.APPLIED
            && event.iteration() == ticket.responseVersion());
    if (applied.isEmpty()) {
      replan(execution, UUID.randomUUID(), "Missing execution evidence. Inspect first.");
      return;
    }
    final MaintenanceEventDbo event = applied.orElseThrow();
    final String operation = "planId " + event.planId() + "\n" + event.detail();
    final String evidence;
    try {
      evidence = ticket.maintenance().orElseThrow().scope() == Scope.CODEBASE_MEMORY
          ? "\n" + operations.verifyCodebaseInstallation() : "";
    } catch (final IOException | IllegalArgumentException failure) {
      TicketExecution.checkInterrupted();
      log.warn("Cannot verify the installed Codebase Memory for {}", ticket.id(), failure);
      if (execution.recovered().isPresent()) {
        TicketStepOutcome.fail(execution, verificationFailure(
            execution.recovered().orElseThrow().diagnostics()));
      } else {
        attempts.reject(execution, ticket,
            invocation(execution, source, ticket, PromptType.MAINTENANCE_VERIFY, operation),
            TicketMaintenance::verificationFailure);
      }
      return;
    }
    final Optional<Result> answer = ask(execution, source, ticket, PromptType.MAINTENANCE_VERIFY,
        operation + evidence);
    if (answer.isEmpty()) {
      return;
    }
    final Result result = answer.orElseThrow();
    if (result.reply() instanceof MaintenanceVerification proof) {
      execution.owned(() -> execution.store().advanceMaintenance(execution.ticket().toBuilder()
          .status(TicketStatus.TEST).ticketSubState(Optional.empty()).ready(false).build(),
          event.planId(), Phase.VERIFIED, proof.evidence()));
    } else {
      TicketStepOutcome.park(execution, result);
    }
  }

  private static TicketDiagnosticDbo verificationFailure(AttemptDiagnostics attempt) {
    return attempt.failure(Origin.VALIDATION, "CODEBASE_VERIFICATION_FAILED",
            "Verify installed Codebase Memory")
        .expected("Installed executable matches the pinned release archive.")
        .observed("Could not verify Codebase Memory. Check the installed file and release access. "
            + "Retry checks the existing installation without reinstalling.")
        .completed("No installation attempted during verification.")
        .uncertainty("The release or installed executable could not be confirmed.").build();
  }

  private Optional<Result> ask(TicketExecution execution, Path source, TicketDbo ticket,
      PromptType type, String reason) throws IOException {
    return attempts.obtain(execution, ticket, invocation(execution, source, ticket, type, reason));
  }

  private static Invocation invocation(TicketExecution execution, Path source, TicketDbo ticket,
      PromptType type, String reason) {
    final PromptWork work = PromptWork.builder().reason(Optional.of(reason))
        .boardCheckout(Optional.of(execution.store().checkout().toString())).build();
    return new Invocation(type, work,
        type == PromptType.MAINTENANCE_PLAN ? ticket.suggestedDesignEngine()
            : ticket.suggestedImplementationEngine(), source);
  }

  private static Optional<MaintenanceEventDbo> latest(TicketExecution execution) {
    return execution.store().maintenanceEvents().requireAll(execution.id()).stream()
        .max(Comparator.comparingLong(MaintenanceEventDbo::version));
  }

  private static void replan(TicketExecution execution, UUID plan, String reason) {
    execution.owned(() -> execution.store().advanceMaintenance(execution.ticket().toBuilder()
        .ticketSubState(Optional.of(STEPS.MAINTENANCE_PLAN)).ready(true).build(),
        plan, Phase.STOPPED, reason));
  }
}
