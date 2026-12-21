package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Invocation;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.YoloPlan;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.YoloResult;

@Component
@RequiredArgsConstructor
class TicketYolo {
  private final TicketStepAttempts attempts;
  private final YoloApproval approvals;
  private final TicketStepHistory history;

  void run(TicketExecution execution, TicketDbo ticket) throws IOException {
    final boolean plan = ticket.ticketSubState().orElseThrow()
        == TicketStatus.RUNNING.substate().YOLO_PLAN;
    final Optional<String> scope = plan ? Optional.of("Read-only planning and human review.")
        : approvals.consume(execution, ticket);
    if (scope.isEmpty()) {
      // Restart, interrupted invocation, retry or follow-up. Never replay a computer operation.
      execution.owned(() -> execution.store().tickets().saveTicket(YoloApproval.unready(ticket)));
      return;
    }
    final Path workspace = execution.store().yoloWorkspace(ticket.id());
    final PromptWork work = PromptWork.builder().reason(scope)
        .progress(history.progress(execution, ticket).or(() -> history.previousExecution(execution)))
        .boardCheckout(Optional.of(execution.store().checkout().toString())).build();
    final Invocation invocation = plan
        ? new Invocation(PromptType.YOLO_PLAN, work, ticket.suggestedDesignEngine(),
            workspace, Access.READ_ONLY)
        : new Invocation(PromptType.YOLO_EXECUTE, work, ticket.suggestedImplementationEngine(),
            workspace, Access.YOLO);
    attempts.obtain(execution, ticket, invocation).ifPresent(result -> finish(execution, result));
  }

  private void finish(TicketExecution execution, Result result) {
    if (result.reply() instanceof YoloPlan plan) {
      execution.owned(() -> execution.store().input().reviewYolo(execution.id(),
          execution.ticket().version(), plan.review(), result.request().id()));
    } else if (result.reply() instanceof YoloResult) {
      execution.owned(() -> execution.store().tickets().saveTicket(execution.ticket().toBuilder()
          .status(TicketStatus.TEST).ticketSubState(Optional.empty()).ready(false).build()));
    } else {
      TicketStepOutcome.park(execution, result);
    }
  }
}
