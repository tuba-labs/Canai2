package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo.Hook;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Replacement;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;

@Component
@RequiredArgsConstructor
class BuildRepair {
  private final TicketStageHooks hooks;
  private final ResourceLeaseManager resources;
  private final TicketProgress progress;

  Prepared prepare(TicketExecution execution, RepairWorkspace workspace) throws IOException {
    final Hook verifier = hooks.verifier(execution);
    final Checkout checkout = workspace.combine(execution);
    return new Prepared(checkout, verifier, workspace.git().repairIndex(checkout.directory()));
  }

  void verify(TicketExecution execution, TicketRepairDbo attempt, RepairWorkspace workspace,
      Prepared prepared, List<Replacement> replacements) throws IOException, InterruptedException {
    final Checkout checkout = prepared.checkout();
    final RepairEdits edits = new RepairEdits(checkout, workspace.git());
    final PromptWork context = PromptWork.builder().sourceRef(Optional.of(checkout.head()))
        .targetRef(checkout.reworkTarget()).build();
    final Duration timeout = Duration.ofMinutes(30);
    try (final Run run = resources.open(execution.board().id(), attempt.id(), timeout,
        Instant.now().plus(timeout))) {
      if (!progress.awaitBuild(execution, attempt.id(), run)) {
        throw new RepairStopped("No build capacity available. Try again when resources are free.");
      }
      execution.owned(() -> {
        execution.store().repairs().requireCurrent(execution.lease(), attempt);
        prepared.check(workspace);
        edits.apply(replacements);
        return null;
      });
      hooks.verifyRepair(execution, prepared.verifier(), context, checkout.directory());
    }
    edits.verify();
    prepared.check(workspace);
  }

  record Prepared(Checkout checkout, Hook verifier, String index) {
    void check(RepairWorkspace workspace) {
      workspace.git().verifyRepair(workspace.board(), checkout);
      if (!index.equals(workspace.git().repairIndex(checkout.directory()))) {
        throw new RepairStopped("The prepared merge changed. Review it before choosing Rework.");
      }
    }
  }
}
